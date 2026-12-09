RexxHTTP
========

RexxHTTP is hosted on:

- <https://rexx.epbcn.com/rexxhttp/> (daily builds *and* releases,
  full documentation).
- <https://github.com/JosepMariaBlasco/rexxhttp/> (releases only,
  documentation is partial due to the limitations of GitHub highlighting).

This is the processor on its own: the classes, the program that Apache
runs, and their test suite. It has no installer and no sample site. If you
want to learn, to teach, or just to try RexxHTTP on a clean machine, you want
[RexxHTTP for Education](https://rexx.epbcn.com/rexxhttp-education/)
(<https://github.com/JosepMariaBlasco/rexxhttp-education>): the same
processor with installers for Windows, Linux and macOS, a sample site
and examples you can read and run.

What it is
----------

RexxHTTP is a rexxlet processor for [ooRexx](https://en.wikipedia.org/wiki/Object_REXX):
it lets you write web rexxlets as ordinary ooRexx programs running under
CGI on [Apache](https://httpd.apache.org/), or on a server without Apache's
`Action` through an adapter and RexxHTTP's neutral invocation contract.
An adapter for [Tomcat](tomcat/readme.md) comes with it (experimental). A rexxlet receives a `request`
and a `response` object and produces its body with ordinary `Say` or
`CharOut`; the `request` and `response` objects are also placed in the
environment as `.request` and `.response`.

The central design idea is *lazy headers*: a rexxlet may write body content
before fixing the response headers, and the headers are emitted on the
first flush. This is made possible by a buffered output stream that sits
between the rexxlet and Apache.

RexxHTTP is written by Josep Maria Blasco
&lt;<josep.maria.blasco@epbcn.com>&gt; and distributed
under [the Apache 2.0 license](LICENSE). Some files may
contain contributions from other authors, as attributed
in the corresponding copyright notices.

Download
--------

<https://rexx.epbcn.com/rexxhttp/rexxhttp-latest.zip>.

Requirements
------------

- [ooRexx](https://www.oorexx.org/) 5.3.0 r13807 or later.
- [Apache](https://httpd.apache.org/) 2.4 or later,
  with `cgid` and `actions` enabled.

Installation
------------

By hand: you tell Apache which files are rexxlets, and that `RexxHTTP.rex`
is the program that runs them. The Installation chapter of the manual
([rexxhttp.pdf](rexxhttp.pdf), or [`book/`](book/installation.html) as HTML)
explains it; [`tests/http/readme.md`](tests/http/readme.md) describes a
complete working configuration, the one the test suite sets up.

For an installer that does it all, see
[RexxHTTP for Education](https://rexx.epbcn.com/rexxhttp-education/).

Trying it in an AI assistant
----------------------------

If you'd like to experiment with RexxHTTP inside an AI assistant, you can
try our skill at <https://rexx.epbcn.com/skills/rexxhttp.md>, part of the
[Rexx skills collection](https://rexx.epbcn.com/skills/).

History
-------

RexxHTTP grew out of a rexxlet processor first published in 2006
(version 0.1, with [a full 73-page manual](https://www.epbcn.com/pdf/josep-maria-blasco/2006-11-02-RexxHttp-Servlet-programming-in-Rexx.pdf))
and rewritten in 2017 (version 0.2), which today serves
some 40,000 URLs in production at
epbcn.com and other sites. This release is a clean, distilled 1.0:
the dead branches of the original (mod_rexx, OS/2, Microsoft IIS, the RSP page compiler)
are gone, and the documentation describes only what is actually verified
against the code.

Repository layout
-----------------

- [`src/`](src/) — the processor and its classes
  ([`RexxHTTP.rex`](src/RexxHTTP.rex),
  [`HTTP.Request.cls`](src/HTTP.Request.cls),
  [`HTTP.Response.cls`](src/HTTP.Response.cls),
  [`HTTP.OutputStream.cls`](src/HTTP.OutputStream.cls),
  [`HTTP.Cookie.cls`](src/HTTP.Cookie.cls)).
- [`tests/`](tests/) — the RexxHTTP test suite and a copy of the ooRexx test framework.
- `rexxhttp.pdf`, `book/` — the manual (the reference), built: PDF and HTML.
- `docbook/` — the sources of the manual.

Some sites that use RexxHTTP
----------------------------

+ [This site](./)
+ [Espacio psicoanalítico de Barcelona](https://www.epbcn.com) (<https://www.epbcn.com>).
+ [La cuadrícula de Cerdà](https://eixample.epbcn.com) (<https://eixample.epbcn.com>).
+ [Blog de Josep Maria Blasco](https://blog.jmblasco.com) (<https://blog.jmblasco.com>).
+ [Gabinete de Psicoterapia](https://www.psicoterapiabcn.com) (<https://www.psicoterapiabcn.com>).
