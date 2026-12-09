#!/usr/bin/env rexx
/******************************************************************************/
/*                                                                            */
/* build.rex - Builds RexxHTTP's adapter for Tomcat, and a web application    */
/* =======================================================================    */
/*                                                                            */
/* This file is part of the RexxHTTP package                                  */
/* [See https://rexx.epbcn.com/rexxhttp/]                                     */
/*                                                                            */
/* Rony G. Flatscher, Claude, 2026-12-07; Josep Maria Blasco, Claude,         */
/* 2026-12-09 (no site of its own: any site, or none).                        */
/*                                                                            */
/* License: Apache License 2.0 (https://www.apache.org/licenses/LICENSE-2.0)  */
/*                                                                            */
/******************************************************************************/
/*                                                                            */
/* Usage:                                                                     */
/*                                                                            */
/*   rexx build.rex <catalina_home>                                           */
/*      compiles the servlet and the filter (src/) into                       */
/*      out/rexxhttp-servlet.jar                                              */
/*                                                                            */
/*   rexx build.rex <catalina_home> <site folder> [<name>]                    */
/*      also assembles a web application: the files of the site folder,       */
/*      WEB-INF/lib/rexxhttp-servlet.jar, RexxHTTP's processor (../src) in    */
/*      WEB-INF/rexxhttp, and WEB-INF/web.xml (the site's own, if it has      */
/*      one; else web.xml, next to this program). Results: out/<name>/ and    */
/*      out/<name>.war (name: default "rexxhttp"). Copy either into Tomcat's  */
/*      webapps folder.                                                       */
/*                                                                            */
/* Paths with blanks go in double quotes. It can also be called as a routine */
/* with its arguments apart: Call "build.rex" catalina_home, site, name (a    */
/* program that builds a site with it need not go through the shell, where   */
/* Windows passes the quotes on); it returns 0 when all went well.            */
/*                                                                            */
/* Needs a JDK 17 or later (javac and jar on the PATH) and Tomcat 10.1 or 11  */
/* (its lib/servlet-api.jar). Files and folders whose names start with "."    */
/* are not copied from the site. out/ is made next to this program, and       */
/* emptied first.                                                             */
/*                                                                            */
/******************************************************************************/

  -- Called as a routine, the arguments come apart. From the command line
  -- they come as one string, and on Windows a program started by another
  -- gets them with their double quotes: they are taken off here.
  If Arg() > 1 Then Do
    catalina = Arg(1); site = Arg(2); name = Arg(3)
  End
  Else Do
    args = SplitArgs(Arg(1))
    catalina = args[1]; site = args[2]; name = args[3]
    If catalina == .nil Then catalina = ""
    If site     == .nil Then site     = ""
    If name     == .nil Then name     = ""
  End
  If catalina = "" Then Do
    Say "build.rex: builds RexxHTTP's adapter for Tomcat (and a web application)"
    Say "usage: rexx build.rex <catalina_home> [<site folder> [<name>]]"
    Exit 1
  End
  If name = "" Then name = "rexxhttp"

  s    = .File~separator
  here = FileSpec("Location", .context~package~name)   -- ends with s
  out  = here"out"
  rexxhttp = here".."s"src"                             -- the processor

  api = catalina || s"lib"s"servlet-api.jar"
  If \SysIsFile(api) Then Call Fail "not found:" api
  If \SysIsFile(rexxhttp || s"RexxHTTP.rex") Then Call Fail "not found:" rexxhttp || s"RexxHTTP.rex"
  If site \= "", \SysIsFileDirectory(site) Then Call Fail "not a folder:" site

  -- Start from an empty out/
  If s == "\" Then Address System 'if exist "'out'" rd /s /q "'out'"'
              Else Address System 'rm -rf "'out'"'

  -- 1. The servlet and the filter, as a jar
  java = here"src"s"org"s"rexxla"s"rexxhttp"s
  Call Run 'javac --release 17 -cp "'api'" -d "'out || s'classes"' -
           '"'java'RexxHTTPServlet.java" "'java'RexxHTTPTailFilter.java"'
  Call Run 'jar cf "'out || s'rexxhttp-servlet.jar" -C "'out || s'classes" .'
  If site == "" Then Do
    Say "built:" out || s"rexxhttp-servlet.jar"
    Exit 0
  End

  -- 2. The web application: the site, the jar, the processor, web.xml
  app = out || s || name
  Call CopyTree site, app
  Call CopyFile out || s"rexxhttp-servlet.jar", app || s"WEB-INF"s"lib"
  Call CopyTree rexxhttp, app || s"WEB-INF"s"rexxhttp"
  If \SysIsFile(app || s"WEB-INF"s"web.xml") Then
    Call CopyFile here"web.xml", app || s"WEB-INF"

  -- 3. The same, packed as a .war
  Call Run 'jar cf "'out || s || name'.war" -C "'app'" .'
  Say "built:" app "and" out || s || name".war (copy one of them into Tomcat's webapps folder)"
  Exit 0

SplitArgs: Procedure  -- the words of a command line; "a b" is one word
  Parse Arg line
  words = .Array~new
  Do Forever
    line = line~strip("L")
    If line == "" Then Leave
    If line~left(1) == '"' Then Parse Var line '"' word '"' line
    Else                        Parse Var line word line
    words~append(word)
  End
  Return words

Run:              -- runs a command, stops if it fails
  Address System Arg(1)
  If rc <> 0 Then Call Fail "failed:" Arg(1)
  Return

CopyFile:         -- copies a file into a folder (made if needed)
  Call MakeDir Arg(2)
  If SysFileCopy(Arg(1), Arg(2) || s || FileSpec("Name", Arg(1))) <> 0 Then
    Call Fail "cannot copy" Arg(1)
  Return

CopyTree:         -- copies a folder's files and subfolders into another one
  Use Arg from, to
  from = from~strip("T", s)
  Call SysFileTree from || s"*", "f.", "FSO"
  Do i = 1 To f.0
    rel = f.i~substr(from~length + 2)                   -- the path below "from"
    If Hidden(rel) Then Iterate
    dir = to
    If rel~pos(s) > 0 Then dir = to || s || rel~left(rel~lastPos(s) - 1)
    Call CopyFile f.i, dir
  End
  Return

Hidden: Procedure Expose s   -- does a part of the path start with "."?
  Use Arg rel
  Do part Over rel~makeArray(s)
    If part~left(1) == "." Then Return .true
  End
  Return .false

MakeDir:          -- makes a folder and the folders above it
  If SysIsFileDirectory(Arg(1)) Then Return
  Call MakeDir FileSpec("Location", Arg(1)~strip("T", s))
  Call SysMkDir Arg(1)
  Return

Fail:
  Say "build.rex:" Arg(1)
  Exit 2
