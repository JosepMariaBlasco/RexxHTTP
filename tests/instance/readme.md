RexxHTTP — tests in interpreter instances
=========================================

An adapter can run RexxHTTP without starting a program for each request: in
an interpreter instance of its own, several in one process, one per thread
(BSF4ooRexx in a servlet container does this). It then hands the processor
the request in the instance's `.local`, under `rexxhttp.env` (the variables)
and `rexxhttp.input` (the body), because the environment and the standard
input of the process are shared by every instance. The manual's section "In
an Interpreter Instance of the Adapter's Own" describes the contract.

These tests check it without Apache and without Java:

| File | What it is |
|---|---|
| `echo.rxl` | A rexxlet that answers with what its request carries. |
| `driver.rex` | A minimal adapter: fills `.local~rexxhttp.env` (and `.local~rexxhttp.input` for a POST), redirects `.output` to a file, calls `RexxHTTP.rex`. It also fills the *process* environment with decoys that must never be read. |
| `instances.cpp` | Starts N interpreter instances, one per thread, in one process, and has them run `driver.rex` at the same time, each with its own request. |
| `run.sh` | Builds `instances.cpp` and checks the results. |

Run them with ooRexx's headers and libraries under a prefix (default
`/usr/local`) and a C++ compiler:

```
sh tests/instance/run.sh [OOREXX_PREFIX]
```

They pass when every instance sees its own method, arguments, body and a
variable of its own (before and after the others ran) and none of the
decoys: 8 instances that each wait 1 s inside the rexxlet (they must
overlap), then 20 rounds of 32 instances at once.
