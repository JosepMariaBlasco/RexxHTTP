/*
 * This file is part of the RexxHTTP package [https://rexx.epbcn.com/rexxhttp/]
 *
 * RexxHTTPTailFilter: lets a rexxlet have a path after its name, as under
 * Apache (/site/report.rxl/2026/12 runs report.rxl, PATH_INFO /2026/12).
 *
 * Tomcat's mapping *.rxl only matches a path that ends in .rxl. This filter,
 * mapped to /*, looks for a ".rxl/" in the path; when the part before the
 * "/" is a file of the web application, it hands the request to the
 * servlet named by the init parameter "servlet" (default "RexxHTTP"), with
 * the rexxlet and the rest in two request attributes. Every other request
 * passes unchanged.
 *
 * Init parameters (optional):
 *   servlet     the RexxHTTPServlet's name in web.xml, default "RexxHTTP"
 *   extensions  the extensions that may have a path after them, default "rxl"
 *
 * Rony G. Flatscher, Claude, 2026-12-07. Apache License 2.0, as RexxHTTP.
 */
package org.rexxla.rexxhttp;

import jakarta.servlet.FilterChain;
import jakarta.servlet.FilterConfig;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpFilter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.File;
import java.io.IOException;
import java.util.Locale;

public class RexxHTTPTailFilter extends HttpFilter {

    private static final long serialVersionUID = 1L;

    static final String DOC = "org.rexxla.rexxhttp.doc";
    static final String TAIL = "org.rexxla.rexxhttp.tail";

    private String servlet = "RexxHTTP";
    private String[] extensions = {"rxl"};

    @Override
    public void init(FilterConfig config) throws ServletException {
        super.init(config);
        String s = config.getInitParameter("servlet");
        if (s != null && !s.isBlank()) {
            servlet = s.trim();
        }
        String e = config.getInitParameter("extensions");
        if (e != null && !e.isBlank()) {
            extensions = e.trim().toLowerCase(Locale.ROOT).split("[\\s,]+");
        }
    }

    @Override
    protected void doFilter(HttpServletRequest req, HttpServletResponse resp, FilterChain chain)
            throws IOException, ServletException {
        String path = req.getServletPath() + (req.getPathInfo() == null ? "" : req.getPathInfo());
        String lower = path.toLowerCase(Locale.ROOT);
        for (String ext : extensions) {
            String mark = "." + ext + "/";
            for (int i = lower.indexOf(mark); i >= 0; i = lower.indexOf(mark, i + 1)) {
                String doc = path.substring(0, i + mark.length() - 1);
                String real = getServletContext().getRealPath(doc);
                if (real != null && new File(real).isFile()) {
                    req.setAttribute(DOC, doc);
                    req.setAttribute(TAIL, path.substring(doc.length()));
                    getServletContext().getNamedDispatcher(servlet).forward(req, resp);
                    return;
                }
            }
        }
        chain.doFilter(req, resp);
    }
}
