/* driver.rex -- an adapter that runs RexxHTTP in this interpreter instance,  */
/* as BSF4ooRexx would in a servlet container: the request goes in .local     */
/* (rexxhttp.env, rexxhttp.input), never in the process environment or stdin. */
/*                                                                            */
/*   rexx driver.rex tag method query body sleep outfile                      */
/*   (query and body: "-" for none)                                           */
/*                                                                            */
/* The process environment is filled with values that must NOT be read.       */
Parse Arg tag method query body sleep outfile
If query == "-" Then query = ""
If body  == "-" Then body  = ""
here = FileSpec("Location", .context~package~name)
rexxhttp = here"../../src/RexxHTTP.rex"

Call Value "REQUEST_METHOD", "PROCESS", "ENVIRONMENT"
Call Value "QUERY_STRING",   "a=process", "ENVIRONMENT"
Call Value "X_TAG",          "process", "ENVIRONMENT"

env = .Directory~new
env["REXXHTTP_SCRIPT"] = here"echo.rxl"
env["REQUEST_METHOD"]  = method
env["QUERY_STRING"]    = query
env["REQUEST_URI"]     = "/echo.rxl?"query
env["X_TAG"]           = tag
env["X_SLEEP"]         = sleep
If method == "POST" Then Do
  bodyFile = outfile".body"
  Call CharOut bodyFile, body; Call CharOut bodyFile
  env["CONTENT_LENGTH"] = body~length
  env["CONTENT_TYPE"]   = "application/x-www-form-urlencoded"
  .local~rexxhttp.input = .Stream~new(bodyFile)~~open("read")
End
.local~rexxhttp.env = env

out = .Stream~new(outfile)~~open("write replace")
.output~destination(out)
Call (rexxhttp)
.output~destination
out~close
If method == "POST" Then .local~rexxhttp.input~close
Return 0
