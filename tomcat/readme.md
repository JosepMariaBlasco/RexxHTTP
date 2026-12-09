RexxHTTP under Tomcat
=====================

**Experimental.** Tested on Linux only (Tomcat 10.1 and 11, ooRexx 5.3.0
trunk); Windows and macOS are not tested yet.

Apache runs a rexxlet through its `Action` directive, and RexxHTTP reads what
to run from the trace of Apache's internal redirects. Tomcat has no `Action`.
It reaches RexxHTTP through its **neutral invocation contract** instead (the
manual, "Without Apache's Action"): an adapter tells the processor, in
variables of RexxHTTP's own, the rexxlet to run (`REXXHTTP_SCRIPT`), the
handler and its document when a rexxlet serves another file
(`REXXHTTP_HANDLER`, `REXXHTTP_DOCUMENT`), and the zone (`REXXHTTP_BASE`,
`REXXHTTP_URLBASE`). This folder is that adapter. The manual's chapter
"Running RexxHTTP under Tomcat" explains it in full;
[apache-vs-tomcat-cgi.md](apache-vs-tomcat-cgi.md) explains why Tomcat's own
CGI support is not enough.

Written by Rony G. Flatscher with Claude (7 December 2026), and moved to the
neutral contract, with a timeout, by Josep Maria Blasco with Claude (9
December 2026). Apache License 2.0, as the rest of RexxHTTP.

What is here
------------

| File | What it is |
|---|---|
| `src/org/rexxla/rexxhttp/RexxHTTPServlet.java` | The servlet. Mapped to `*.rxl` (and to the extensions that have a handler), it sets the neutral contract and the usual CGI variables, starts `rexx RexxHTTP.rex`, gives it the request's body on stdin, and sends the CGI headers (`Status:`, `Location:`, `Set-Cookie:`...) and the body to the client. The processor's stderr goes to Tomcat's log. A rexxlet that runs past the timeout is killed. |
| `src/org/rexxla/rexxhttp/RexxHTTPTailFilter.java` | A filter, mapped to `/*`, for a rexxlet with a path after its name (`/report.rxl/2026/12`), which Tomcat's `*.rxl` mapping does not match. |
| `web.xml` | A minimal `WEB-INF/web.xml`: the servlet on `*.rxl`, the filter, `index.rxl` as the welcome file. |
| `build.rex` | Builds `out/rexxhttp-servlet.jar`, and, given a site, a web application. |
| `apache-vs-tomcat-cgi.md` | Apache's CGI and Tomcat's, compared. |

Building
--------

Needs a JDK 17 or later (`javac` and `jar` on the `PATH`), Tomcat 10.1 or 11
(Jakarta EE; `build.rex` compiles against its `lib/servlet-api.jar`), and
ooRexx 5.3.0 r13807 or later.

```
rexx build.rex <catalina_home>
```

compiles the two classes into `out/rexxhttp-servlet.jar`.

```
rexx build.rex <catalina_home> <site folder> [<name>]
```

also assembles a web application from a folder of rexxlets and other files:
the site, `WEB-INF/lib/rexxhttp-servlet.jar`, RexxHTTP's processor (`../src`)
in `WEB-INF/rexxhttp`, where no browser can reach it, and `WEB-INF/web.xml`:
the site's own if it has one, else the `web.xml` of this folder. The results
are `out/<name>/` and `out/<name>.war` (the default name is `rexxhttp`).
Copy either into Tomcat's `webapps` folder, and the site is served at
`/<name>/`.

`out/` is made next to `build.rex`, emptied first, and is not part of the
package. Paths with blanks go in double quotes.

A Rexx program that builds a site with it can call it as a routine, with
its arguments apart, instead of going through the shell (where Windows
passes the quotes on to the program it starts):

```rexx
Call "path/to/tomcat/build.rex" catalina_home, site, "mysite"
If result \== 0 Then Say "the build failed"
```

Using it in a web application of your own
-----------------------------------------

A web application (a WAR) serves rexxlets with three things:

1. `WEB-INF/lib/rexxhttp-servlet.jar`;
2. RexxHTTP's processor in `WEB-INF/rexxhttp/` (`RexxHTTP.rex` and its `.cls`
   files);
3. in `WEB-INF/web.xml`, the servlet mapped to `*.rxl`, and the filter mapped
   to `/*` if a rexxlet may have a path after its name (as in `web.xml`
   here).

Every `*.rxl` file of the application is then a rexxlet. A `hello.rxl`:

```rexx
.response~content_type = "text/plain"
Say "Hello from Tomcat!"
```

The zone (`REXXHTTP_BASE`, `REXXHTTP_URLBASE`) is the web application: its
folder, under its URL prefix (`*` for the `ROOT` application).

Settings
--------

Init parameters of the servlet, in `WEB-INF/web.xml`; all are optional.

| Parameter | Meaning | Default |
|---|---|---|
| `rexx` | The ooRexx interpreter | `rexx`, from Tomcat's `PATH` |
| `processor` | `RexxHTTP.rex`: a path in the application (`/WEB-INF/...`) or on disk | `/WEB-INF/rexxhttp/RexxHTTP.rex` |
| `REXX_PATH` | Where `::Requires` looks. An entry naming a folder of the application (`/lib`) is taken there. On Windows, entries are separated by `;` | none |
| `handler.EXT` | `name /path/handler.rxl`: a rexxlet that serves every `*.EXT` file (Apache: `Action` plus `AddHandler`), as handler `name`. Map `*.EXT` to the servlet too | none |
| `timeout` | Seconds a rexxlet may run before its process is killed (Apache's `Timeout`); `0`, no limit | `300` |
| `env.NAME` | Another environment variable for the processor, e.g. `env.REXXHTTP_LOGERRORS` | none |

The filter has two of its own: `servlet`, the servlet's name in `web.xml`
(default `RexxHTTP`), and `extensions`, the extensions that may have a path
after them (default `rxl`; add the extensions that have a handler, as in
`rxl md`, for `/notes/readme.md/x/y` to reach its handler).

The processor gets `PATH`, `LD_LIBRARY_PATH` or `DYLD_LIBRARY_PATH` (on
Windows: `SystemRoot`, `COMSPEC`, `PATHEXT`, `WINDIR`), `TZ` and `LANG` from
Tomcat, as Apache's CGI passes them. If the `rexx` found there loads the
libraries of another ooRexx, set `rexx` and `env.LD_LIBRARY_PATH` explicitly.

Keep nothing secret outside `WEB-INF`: as under Apache, everything else is
served.
