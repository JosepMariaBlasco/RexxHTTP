/*
 * RexxHTTPServlet: runs RexxHTTP's rexxlets under Tomcat.
 *
 * This file is part of the RexxHTTP package [https://rexx.epbcn.com/rexxhttp/]
 *
 * Tomcat has no Action, so RexxHTTP is reached through its neutral
 * invocation contract (RexxHTTP since 9 Dec 2026, "The neutral invocation
 * contract" in HTTP.Request.cls): this servlet, mapped to *.rxl, names the
 * rexxlet to run (REXXHTTP_SCRIPT), the handler and its document when a
 * rexxlet serves another file (REXXHTTP_HANDLER, REXXHTTP_DOCUMENT) and the
 * zone (REXXHTTP_BASE, REXXHTTP_URLBASE), adds the usual CGI variables,
 * starts "rexx RexxHTTP.rex", gives it the request's body on stdin and sends
 * what it writes (CGI headers, a blank line, the body) to the browser.
 *
 * Init parameters (all optional):
 *   rexx       the ooRexx interpreter, default "rexx" (found on Tomcat's PATH)
 *   processor  RexxHTTP.rex, a path in the web application ("/WEB-INF/...")
 *              or an absolute path; default /WEB-INF/rexxhttp/RexxHTTP.rex
 *   REXX_PATH  passed on as REXX_PATH; an entry naming a folder of the web
 *              application ("/bin") is taken there, any other as it is
 *   timeout    seconds a rexxlet may run before its process is killed
 *              (Apache's Timeout); default 300, 0 for no limit
 *   handler.EXT  "name /path/of/handler.rxl": a rexxlet used as an Action
 *              for every *.EXT file (Apache: Action name /path/of/handler.rxl
 *              plus AddHandler name .EXT), e.g. handler.md = markdown
 *              /bin/markdown.rxl; map *.EXT to this servlet too
 *   env.NAME   any further environment variable NAME for the processor
 *   run        "process" (the default): a "rexx RexxHTTP.rex" process for
 *              each request, as above. "instance": RexxHTTP runs inside
 *              Tomcat, through BSF4ooRexx (its jar in Tomcat's lib), in an
 *              ooRexx interpreter instance for each of Tomcat's threads; the
 *              request goes to it in the instance's .local (rexxhttp.env,
 *              rexxhttp.input; the manual, "In an Interpreter Instance of the
 *              Adapter's Own"), and puts back after each request the .local
 *              the instance had before its first one. rexx and timeout do
 *              not apply; REXX_PATH is set in Tomcat's own environment, where
 *              ::Requires reads it
 *
 * Rony G. Flatscher, Claude, 2026-12-07. Apache License 2.0, as RexxHTTP.
 * 2026-12-09: RexxHTTP's neutral contract instead of Apache's REDIRECT_*
 * variables; the timeout.
 * 2026-12-11: run=instance, after Rony's idea (RexxHTTP since 11 Dec 2026);
 * .local put back after each request, as Rony asked.
 */
package org.rexxla.rexxhttp;

import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.ServletConfig;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

import javax.script.Compilable;
import javax.script.CompiledScript;
import javax.script.ScriptEngine;
import javax.script.ScriptEngineManager;
import javax.script.ScriptException;
import javax.script.SimpleBindings;

public class RexxHTTPServlet extends HttpServlet {

    private static final long serialVersionUID = 1L;

    /** System variables passed on to the processor, as Apache's mod_cgi does. */
    private static final String[] SYSTEM_VARS = {
        "PATH", "SystemRoot", "COMSPEC", "PATHEXT", "WINDIR",     // Windows
        "LD_LIBRARY_PATH", "DYLD_LIBRARY_PATH", "TZ", "LANG"       // Unix
    };

    private String rexx;
    private File processor;
    private long timeout;
    /** Kills the processes that run past the timeout (one thread for the servlet). */
    private ScheduledExecutorService watchdog;
    private String rexxPath;
    private final java.util.Map<String, String> extraEnv = new java.util.LinkedHashMap<>();
    /** extension -> {handler name, handler rexxlet's path in the web application} */
    private final java.util.Map<String, String[]> handlers = new java.util.HashMap<>();

    /** run=instance: RexxHTTP in an interpreter instance of each thread's own. */
    private boolean inInstance;
    private ScriptEngineManager engines;
    /** One BSF4ooRexx engine, so one interpreter instance, for each of Tomcat's threads. */
    private final ThreadLocal<CompiledScript> glue = new ThreadLocal<>();
    /** Engines are created and the glue compiled one thread at a time (see serviceInInstance). */
    private static final Object COMPILE_LOCK = new Object();
    /** Where each thread's instance has RexxHTTP write the response (a Stream). */
    private final ThreadLocal<File> outFile = ThreadLocal.withInitial(() -> {
        try {
            File f = File.createTempFile("rexxhttp-", ".out");
            f.deleteOnExit();
            return f;
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    });

    /**
     * What runs in the instance for each request: it fills .local~rexxhttp.env
     * and .local~rexxhttp.input from the bindings, sends .output to a file of
     * the thread's own, calls RexxHTTP.rex, puts back the .local the instance
     * had before its first request, and returns what it wrote. Everything crosses between
     * Java and Rexx in base64, so that every byte arrives as it was.
     */
    private static final String GLUE = """
        sc = Arg(Arg())~scriptContext
        -- Each request starts from the .local this instance had before its
        -- first request, and leaves it so (Rony, 11 Dec 2026): what a rexxlet
        -- puts in .local is not seen by the next request of the thread. A
        -- shallow copy: what a rexxlet changes inside an object that was
        -- already in .local stays changed. .environment is the process's.
        pristine = .local["REXXHTTP.PRISTINE"]
        If pristine == .nil Then Do
          pristine = .local~copy
          .local["REXXHTTP.PRISTINE"] = pristine
        End
        env = .Directory~new
        data = sc~getAttribute("rexxhttp.env")~decodeBase64
        Do While data \\== ""
          Parse Var data pair "00"x data
          Parse Var pair name "=" value
          env[name] = value
        End
        .local~rexxhttp.env = env
        body = sc~getAttribute("rexxhttp.input")
        If body == .nil Then .local~remove("REXXHTTP.INPUT")
        Else .local~rexxhttp.input = .RexxHTTP.Body~new(body~decodeBase64)
        rexxPath = sc~getAttribute("rexxhttp.rexxpath")
        If rexxPath \\== .nil, Value("REXX_PATH",, "ENVIRONMENT") \\== rexxPath Then
          Call Value "REXX_PATH", rexxPath, "ENVIRONMENT"
        -- RexxHTTP writes to a Stream (HTTP.OutputStream wants one): a file
        -- of this thread's own, rewritten for every request
        outFile = sc~getAttribute("rexxhttp.outfile")
        out = .Stream~new(outFile)
        out~open("write replace")
        .output~destination(out)
        Do
          Call (sc~getAttribute("rexxhttp.processor"))
        Finally
          .output~destination
          out~close
          .local~empty
          .local~putAll(pristine)
          .local["REXXHTTP.PRISTINE"] = pristine
        End
        written = CharIn(outFile, 1, Chars(outFile))
        Call Stream outFile, "C", "Close"
        Return written~encodeBase64

        ::Class RexxHTTP.Body
        ::Method init
          Expose data pos
          Use Strict Arg data
          pos = 1
        ::Method charIn
          Expose data pos
          Use Arg , count
          If count == "" Then count = 1
          count = Min(count, data~length - pos + 1)
          If count <= 0 Then Return ""
          chunk = data~substr(pos, count)
          pos += count
          Return chunk
        """;

    @Override
    public void init(ServletConfig config) throws ServletException {
        super.init(config);
        rexx = param("rexx", "rexx");
        String run = param("run", "process");
        if (!run.equals("process") && !run.equals("instance")) {
            throw new ServletException("RexxHTTPServlet: run is \"process\" or \"instance\", not \"" + run + "\"");
        }
        inInstance = run.equals("instance");
        if (inInstance) {
            engines = new ScriptEngineManager();
            if (engines.getEngineByName("rexx") == null) {
                throw new ServletException("RexxHTTPServlet: run=instance needs BSF4ooRexx (its jar in Tomcat's lib): no \"rexx\" script engine");
            }
        }
        try {
            timeout = Long.parseLong(param("timeout", "300"));
        } catch (NumberFormatException e) {
            throw new ServletException("RexxHTTPServlet: timeout is not a number of seconds");
        }
        watchdog = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "RexxHTTP-watchdog");
            t.setDaemon(true);
            return t;
        });
        String p = param("processor", "/WEB-INF/rexxhttp/RexxHTTP.rex");
        // "/WEB-INF/...": in the web application, else a path on the disk
        processor = new File(p.startsWith("/WEB-INF/") ? getServletContext().getRealPath(p) : p);
        if (!processor.isFile()) {
            throw new ServletException("RexxHTTPServlet: no processor at " + processor);
        }
        rexxPath = config.getInitParameter("REXX_PATH");
        if (rexxPath != null) {
            // entries that name a folder of the web application are taken there
            List<String> parts = new ArrayList<>();
            for (String part : rexxPath.split(java.util.regex.Pattern.quote(File.pathSeparator))) {
                String real = part.startsWith("/") ? getServletContext().getRealPath(part) : null;
                parts.add(real != null && new File(real).isDirectory() ? real : part);
            }
            rexxPath = String.join(File.pathSeparator, parts);
        }
        for (Enumeration<String> e = config.getInitParameterNames(); e.hasMoreElements();) {
            String n = e.nextElement();
            if (n.startsWith("env.") && n.length() > 4) {
                extraEnv.put(n.substring(4), config.getInitParameter(n));
            } else if (n.startsWith("handler.") && n.length() > 8) {
                String[] h = config.getInitParameter(n).trim().split("\\s+", 2);
                if (h.length != 2) {
                    throw new ServletException("RexxHTTPServlet: " + n + " needs a name and a rexxlet");
                }
                handlers.put(n.substring(8).toLowerCase(Locale.ROOT), h);
            }
        }
    }

    @Override
    public void destroy() {
        if (watchdog != null) {
            watchdog.shutdownNow();
        }
        super.destroy();
    }

    private String param(String name, String dflt) {
        String v = getInitParameter(name);
        return v == null || v.isEmpty() ? dflt : v;
    }

    @Override
    protected void service(HttpServletRequest req, HttpServletResponse resp) throws ServletException, IOException {
        // The document asked for: this servlet is mapped to *.rxl, so the
        // servlet path names it; RexxHTTPTailFilter passes a rexxlet with a
        // path after it (/a/b.rxl/x/y) in two attributes; an include has its own.
        String docPath = (String) req.getAttribute(RexxHTTPTailFilter.DOC);
        String tail = (String) req.getAttribute(RexxHTTPTailFilter.TAIL);
        if (tail == null) {
            tail = "";
        }
        if (docPath == null) {
            docPath = (String) req.getAttribute(RequestDispatcher.INCLUDE_SERVLET_PATH);
        }
        if (docPath == null) {
            docPath = req.getServletPath() + (req.getPathInfo() == null ? "" : req.getPathInfo());
        }
        String docFile = getServletContext().getRealPath(docPath);
        if (docFile == null || !new File(docFile).isFile()) {
            resp.sendError(HttpServletResponse.SC_NOT_FOUND);
            return;
        }
        // A document with a handler (two hops, as Apache's Action to a rexxlet)?
        String[] handler = null;
        int dot = docPath.lastIndexOf('.');
        if (dot > docPath.lastIndexOf('/')) {
            handler = handlers.get(docPath.substring(dot + 1).toLowerCase(Locale.ROOT));
        }
        if (handler == null && !docPath.toLowerCase(Locale.ROOT).endsWith(".rxl")) {
            resp.sendError(HttpServletResponse.SC_NOT_FOUND);   // mapped here, but no handler for it
            return;
        }

        if (inInstance) {
            serviceInInstance(req, resp, docPath, tail, docFile, handler);
            return;
        }

        ProcessBuilder pb = new ProcessBuilder(rexx, processor.getAbsolutePath());
        pb.directory(processor.getParentFile());          // as Apache: the CGI program's directory
        Map<String, String> env = pb.environment();
        env.clear();
        for (String n : SYSTEM_VARS) {
            String v = System.getenv(n);
            if (v != null) {
                env.put(n, v);
            }
        }
        buildEnvironment(req, docPath, tail, docFile, handler, env);
        env.putAll(extraEnv);

        Process proc;
        try {
            proc = pb.start();
        } catch (IOException e) {
            log("RexxHTTPServlet: cannot start " + rexx + " " + processor, e);
            resp.sendError(HttpServletResponse.SC_INTERNAL_SERVER_ERROR, "Cannot start the ooRexx interpreter (" + rexx + ")");
            return;
        }

        // The body of the request goes to the processor's stdin, its stderr
        // to Tomcat's log; both in threads of their own, so that a large
        // body or much error output cannot block the processor.
        Thread in = pump(req.getInputStream(), proc.getOutputStream(), true, "stdin");
        final String doc = docPath;
        Thread err = new Thread(() -> logStderr(proc.getErrorStream(), doc), "RexxHTTP-stderr");
        err.setDaemon(true);
        err.start();

        // A rexxlet that runs too long is killed, as Apache's Timeout does:
        // its stdout closes, and what it has written is all that is sent.
        ScheduledFuture<?> killer = timeout <= 0 ? null : watchdog.schedule(() -> {
            if (proc.isAlive()) {
                log("RexxHTTPServlet: " + doc + ": killed after " + timeout + " s");
                proc.destroyForcibly();
            }
        }, timeout, TimeUnit.SECONDS);

        boolean sent = false;
        try (InputStream out = proc.getInputStream()) {
            sendResponse(req, resp, out);
            sent = true;
        } finally {
            if (!sent) {
                // The client went away, or something failed here: the
                // rexxlet's output has nowhere to go any more.
                proc.destroyForcibly();
            }
            if (killer != null) {
                killer.cancel(false);
            }
            try {
                in.join(10000);
                proc.waitFor();
                err.join(2000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                proc.destroyForcibly();
            }
        }
    }

    /**
     * run=instance: the same variables, the body and the response, but RexxHTTP
     * runs in this thread's interpreter instance instead of a process.
     */
    private void serviceInInstance(HttpServletRequest req, HttpServletResponse resp, String docPath,
            String tail, String docFile, String[] handler) throws ServletException, IOException {
        Map<String, String> env = new java.util.LinkedHashMap<>();
        buildEnvironment(req, docPath, tail, docFile, handler, env);
        env.putAll(extraEnv);
        StringBuilder vars = new StringBuilder();
        for (Map.Entry<String, String> e : env.entrySet()) {
            if (vars.length() > 0) {
                vars.append('\0');
            }
            vars.append(e.getKey()).append('=').append(e.getValue());
        }
        Base64.Encoder b64 = Base64.getEncoder();
        SimpleBindings bindings = new SimpleBindings();
        bindings.put("rexxhttp.env", b64.encodeToString(vars.toString().getBytes(StandardCharsets.UTF_8)));
        byte[] body = req.getInputStream().readAllBytes();
        if (body.length > 0) {
            bindings.put("rexxhttp.input", b64.encodeToString(body));
        }
        bindings.put("rexxhttp.processor", processor.getAbsolutePath());
        bindings.put("rexxhttp.outfile", outFile.get().getAbsolutePath());
        if (rexxPath != null) {
            bindings.put("rexxhttp.rexxpath", rexxPath);
        }
        Object out;
        try {
            CompiledScript script = glue.get();
            if (script == null) {
                // One thread at a time: BSF4ooRexx 850 (20261204) fails now and then
                // when several threads compile at once, each with its own engine
                // (measured: ClassCastException in RexxScriptEngine.compile). It
                // happens once per thread, so the lock costs nothing afterwards.
                synchronized (COMPILE_LOCK) {
                    ScriptEngine engine = engines.getEngineByName("rexx");
                    script = ((Compilable) engine).compile(GLUE);
                }
                glue.set(script);
            }
            out = script.eval(bindings);
        } catch (ScriptException e) {
            log("RexxHTTPServlet: " + docPath + ": " + e.getMessage(), e);
            resp.sendError(HttpServletResponse.SC_INTERNAL_SERVER_ERROR, "RexxHTTP could not run in this thread's interpreter instance");
            return;
        }
        byte[] response = out == null ? new byte[0] : Base64.getDecoder().decode(out.toString());
        sendResponse(req, resp, new ByteArrayInputStream(response));
    }

    /** The CGI variables, and RexxHTTP's neutral invocation contract. */
    private void buildEnvironment(HttpServletRequest req, String docPath, String tail, String docFile,
                                  String[] handler, Map<String, String> env) {
        String root = getServletContext().getRealPath("/");
        if (root.length() > 1 && (root.endsWith("/") || root.endsWith("\\"))) {
            root = root.substring(0, root.length() - 1);
        }
        String context = req.getContextPath();               // "" for ROOT
        String uri = req.getRequestURI();
        String query = req.getQueryString();

        put(env, "GATEWAY_INTERFACE", "CGI/1.1");
        put(env, "SERVER_SOFTWARE", getServletContext().getServerInfo());
        put(env, "SERVER_NAME", req.getServerName());
        put(env, "SERVER_ADDR", req.getLocalAddr());
        put(env, "SERVER_PORT", String.valueOf(req.getServerPort()));
        put(env, "SERVER_PROTOCOL", req.getProtocol());
        put(env, "SERVER_SIGNATURE", "<address>" + getServletContext().getServerInfo() + " Server at "
                + req.getServerName() + " Port " + req.getServerPort() + "</address>\n");
        put(env, "REQUEST_SCHEME", req.getScheme());
        if (req.isSecure()) {
            put(env, "HTTPS", "on");
        }
        put(env, "REQUEST_METHOD", req.getMethod());
        put(env, "REQUEST_URI", query == null ? uri : uri + "?" + query);   // as Apache: with the query
        put(env, "QUERY_STRING", query == null ? "" : query);
        put(env, "DOCUMENT_ROOT", root);
        put(env, "CONTEXT_PREFIX", context);
        put(env, "CONTEXT_DOCUMENT_ROOT", root);
        put(env, "REMOTE_ADDR", req.getRemoteAddr());
        put(env, "REMOTE_HOST", req.getRemoteHost());
        put(env, "REMOTE_PORT", String.valueOf(req.getRemotePort()));
        put(env, "REMOTE_USER", req.getRemoteUser());
        put(env, "AUTH_TYPE", req.getAuthType());
        put(env, "CONTENT_TYPE", req.getContentType());
        long len = req.getContentLengthLong();
        if (len >= 0) {
            put(env, "CONTENT_LENGTH", String.valueOf(len));
        }

        // RexxHTTP's neutral invocation contract: what to run, and the zone.
        // The zone is the web application: its directory, under its URL
        // prefix ("*" for the ROOT application).
        String urlbase = context.isEmpty() ? "*" : context;
        put(env, "REXXHTTP_BASE", root);
        put(env, "REXXHTTP_URLBASE", urlbase);
        if (handler == null) {
            // A rexxlet: it is what runs; a path after it is its PATH_INFO.
            put(env, "REXXHTTP_SCRIPT", docFile + tail);
            put(env, "SCRIPT_NAME", context + docPath);
        } else {
            // A document with a handler (Apache: Action + AddHandler): the
            // handler rexxlet runs, the document is what it serves.
            put(env, "REXXHTTP_SCRIPT", getServletContext().getRealPath(handler[1]));
            put(env, "REXXHTTP_HANDLER", handler[0]);
            put(env, "REXXHTTP_DOCUMENT", docFile + tail);
            put(env, "SCRIPT_NAME", context + handler[1]);
        }
        if (!tail.isEmpty()) {
            put(env, "PATH_INFO", tail);
        }
        if (rexxPath != null) {
            put(env, "REXX_PATH", rexxPath);
        }

        // Every request header as HTTP_*, as Apache: except Proxy (httpoxy)
        // and the credentials (Authorization, Proxy-Authorization).
        for (Enumeration<String> e = req.getHeaderNames(); e.hasMoreElements();) {
            String h = e.nextElement();
            String u = h.toUpperCase(Locale.ROOT);
            if (u.equals("PROXY") || u.equals("AUTHORIZATION") || u.equals("PROXY-AUTHORIZATION")
                    || u.equals("CONTENT-TYPE") || u.equals("CONTENT-LENGTH")) {
                continue;
            }
            List<String> values = new ArrayList<>();
            for (Enumeration<String> v = req.getHeaders(h); v.hasMoreElements();) {
                values.add(v.nextElement());
            }
            put(env, "HTTP_" + u.replace('-', '_'), String.join(u.equals("COOKIE") ? "; " : ", ", values));
        }
    }

    private static void put(Map<String, String> env, String name, String value) {
        if (value != null) {
            env.put(name, value);
        }
    }

    /** Reads the CGI headers, sets status and headers, copies the body. */
    private void sendResponse(HttpServletRequest req, HttpServletResponse resp, InputStream out)
            throws IOException, ServletException {
        int status = 200;
        String reason = null;
        String location = null;
        List<String[]> headers = new ArrayList<>();
        boolean any = false;
        String line;
        while ((line = readLine(out)) != null) {
            if (line.isEmpty()) {
                break;
            }
            any = true;
            int colon = line.indexOf(':');
            if (colon <= 0) {
                log("RexxHTTPServlet: not a header line: " + line);
                continue;
            }
            String name = line.substring(0, colon).trim();
            String value = line.substring(colon + 1).trim();
            if (name.equalsIgnoreCase("Status")) {
                String[] s = value.split(" ", 2);
                try {
                    status = Integer.parseInt(s[0]);
                    reason = s.length > 1 ? s[1] : null;
                } catch (NumberFormatException e) {
                    log("RexxHTTPServlet: bad Status: " + value);
                }
            } else if (name.equalsIgnoreCase("Location")) {
                location = value;
            } else {
                headers.add(new String[] {name, value});
            }
        }
        if (!any) {
            resp.sendError(HttpServletResponse.SC_INTERNAL_SERVER_ERROR, "RexxHTTP sent no headers (see Tomcat's log)");
            out.transferTo(OutputStream.nullOutputStream());
            return;
        }
        // Location without Status, as Apache: a local path is served from
        // here (an internal redirect), a URL becomes a 302.
        if (location != null && status == 200) {
            if (location.startsWith("/")) {
                out.transferTo(OutputStream.nullOutputStream());
                String target = location.startsWith(req.getContextPath() + "/")
                        ? location.substring(req.getContextPath().length()) : location;
                getServletContext().getRequestDispatcher(target).forward(req, resp);
                return;
            }
            status = 302;
        }
        resp.setStatus(status);
        if (location != null) {
            resp.setHeader("Location", location);
        }
        for (String[] h : headers) {
            if (h[0].equalsIgnoreCase("Content-Type")) {
                resp.setContentType(h[1]);
            } else {
                resp.addHeader(h[0], h[1]);
            }
        }
        if (reason != null && status >= 400) {
            // Tomcat has no reason phrases in HTTP/1.1 responses; keep it for the log
            log("RexxHTTPServlet: " + req.getRequestURI() + ": " + status + " " + reason);
        }
        OutputStream body = resp.getOutputStream();
        out.transferTo(body);
        body.flush();
    }

    /** One header line, ending in LF or CRLF, read byte by byte (the body may be binary). */
    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        int c;
        while ((c = in.read()) != -1) {
            if (c == '\n') {
                break;
            }
            b.write(c);
        }
        if (c == -1 && b.size() == 0) {
            return null;
        }
        byte[] a = b.toByteArray();
        int n = a.length > 0 && a[a.length - 1] == '\r' ? a.length - 1 : a.length;
        return new String(a, 0, n, StandardCharsets.ISO_8859_1);
    }

    private Thread pump(InputStream from, OutputStream to, boolean close, String what) {
        Thread t = new Thread(() -> {
            try (to) {
                from.transferTo(to);
            } catch (IOException e) {
                // the processor did not read everything: nothing to do
            }
        }, "RexxHTTP-" + what);
        t.setDaemon(true);
        t.start();
        return t;
    }

    private void logStderr(InputStream err, String docPath) {
        try {
            String text = new String(err.readAllBytes(), StandardCharsets.UTF_8).strip();
            if (!text.isEmpty()) {
                log("RexxHTTP " + docPath + ": " + text);
            }
        } catch (IOException e) {
            // ignore
        }
    }
}
