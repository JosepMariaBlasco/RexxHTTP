# CGI under Apache and under Tomcat: the differences

Compared on 07/12/2026: Apache httpd 2.4.x from its source (`server/util_script.c`,
`modules/generators/cgi_common.h`) and documentation; Tomcat 11.0.29's `CGIServlet` from its
source (`java/org/apache/catalina/servlets/CGIServlet.java`) and measured with a Rexx CGI
script that prints its environment.

## The same

Both follow CGI 1.1 (RFC 3875). Both set `GATEWAY_INTERFACE`, `SERVER_NAME`, `SERVER_PORT`,
`SERVER_PROTOCOL`, `SERVER_SOFTWARE`, `REQUEST_METHOD`, `QUERY_STRING`, `CONTENT_TYPE`,
`CONTENT_LENGTH`, `PATH_INFO`, `PATH_TRANSLATED`, `SCRIPT_NAME`, `REMOTE_ADDR`, `REMOTE_HOST`,
`REMOTE_USER`, `AUTH_TYPE`, `REMOTE_IDENT`, and also `REQUEST_URI` and `SCRIPT_FILENAME`.
A POST body comes on stdin in both.

## Different

| | Apache (mod_cgi) | Tomcat (CGIServlet) |
|---|---|---|
| `Action` (a CGI program for a type of file) | yes: `Action` plus `AddHandler`/`SetHandler`, with `REDIRECT_*` variables | **no**: only scripts below `cgiPathPrefix` (e.g. `WEB-INF/cgi`) |
| `SERVER_SOFTWARE` | `Apache/2.4.x (...)` | `TOMCAT` |
| `SCRIPT_NAME` | the URL path of the script | **without the web application's context path** (`/cgi-bin/env.rex` for `/cgitest/cgi-bin/env.rex`), contrary to RFC 3875 |
| `REQUEST_URI` | with the query string | without it |
| Further variables | `DOCUMENT_ROOT`, `SERVER_ADDR`, `REMOTE_PORT`, `REQUEST_SCHEME`, `SERVER_ADMIN`, `SERVER_SIGNATURE`, `CONTEXT_PREFIX`, `CONTEXT_DOCUMENT_ROOT`, `HTTPS`, `REDIRECT_*`, variables of `SetEnv` | none of them; only `X_TOMCAT_SCRIPT_PATH` |
| Request headers (`HTTP_*`) | all, except `Proxy` (httpoxy) and the credentials (`Authorization` only with `CGIPassAuth On`) | only `ACCEPT*`, `CACHE-CONTROL`, `COOKIE`, `HOST`, `IF-*`, `REFERER`, `USER-AGENT` (init parameter `envHttpHeaders`); `X-Demo: hi` arrived empty, and so would `Transfer-Encoding` |
| System variables | `PATH`, `LD_LIBRARY_PATH`/`DYLD_LIBRARY_PATH`; Windows `SystemRoot`, `COMSPEC`, `PATHEXT`, `WINDIR` | **none** (`PATH` empty), unless `passShellEnvironment` or `environment-variable-NAME` |
| `Location:` without `Status:` | a path (`/x`): an internal redirect; a URL: 302 | **neither**: 200 with a `Location` header (the browser stays); `Status: 302 Found` must be written too |
| Methods | all | GET and POST (`cgiMethods`); a PUT gives 405 |
| Query without `=` as command-line arguments | yes (old CGI rule) | no, off since 2019 (CVE-2019-0232, `enableCmdLineArguments`) |
| The program that runs a script | the `#!` line (Windows also the registry, `ScriptInterpreterSource`) | one program for all scripts (`executable`, default `perl`); the `#!` line is ignored |
| Switched on | `mod_cgi`/`mod_cgid`, `ScriptAlias` or `Options +ExecCGI` | per web application: `CGIServlet` in `WEB-INF/web.xml`, and `privileged="true"` in its `META-INF/context.xml` |

## What follows for RexxHTTP

RexxHTTP needs the `Action`: `RexxHTTP.rex` learns the requested rexxlet from
`PATH_TRANSLATED`, tells a direct hit by an empty `REDIRECT_HANDLER`, takes its zone from
`REDIRECT_REXXHTTP_BASE`/`REDIRECT_REXXHTTP_URLBASE` (one hop) or `REDIRECT_REDIRECT_*` (a
rexxlet used as an Action), and reads `REQUEST_URI` with its query string, `DOCUMENT_ROOT`,
`SERVER_SIGNATURE`, `HTTP_TRANSFER_ENCODING` and any `HTTP_*` the rexxlet asks for. Tomcat's
`CGIServlet` gives none of the `REDIRECT_*` and only some of the rest, so RexxHTTP cannot run
on it unchanged. Since 09/12/2026 RexxHTTP has a second way in for such servers, its neutral
invocation contract (`REXXHTTP_SCRIPT` and its companions), and the adapter ([readme.md](readme.md))
uses it.
