@echo off
SET HOUR=%TIME:~0,2%
IF "%HOUR:~0,1%" == " " SET HOUR=0%HOUR:~1,1%
set mydate=%date:~10,4%%date:~4,2%%date:~7,2%%HOUR%%time:~3,2%
echo %mydate%

::  repofile is location of latest daemon-erp.jar...preferrably UNC path..i.e. \\someserver\somedir\daemon-erp.jar 
::  uncomment below line to engage once UNC repo path is defined
:: set "repofile=\\someserver\somedir\daemon-erp.jar"
:: set "repofile2=\\someserver\somedir\bsmf.jar"
set "destfile=C:\DaemonERP\dist\daemon-erp.jar"
set "destfile2=C:\DaemonERP\dist\bsmf.jar"

IF EXIST "%repofile%" (
    @echo "copying repo daemon-erp.jar".
    copy /Y "%repofile%" "%destfile%"
) else (
    @echo "repo file daemon-erp.jar does not exist...using current"
)
IF EXIST "%repofile2%" (
    @echo "copying repo bsmf.jar".
    copy /Y "%repofile2%" "%destfile2%"
) else (
    @echo "repo file bsmf.jar does not exist...using current"
)


set PATCHDIR=
set PATCH=
set PATCHVER=


if exist .update set /P PATCH=<.update

set "ARGS=%*"

if exist .bspem (
set "ARGS=%ARGS% -sshkey"
)


@echo "using args: %ARGS%"

set PATCHDIR="%~dp0\patches\%PATCH%"

if exist .update (
@echo "%mydate% found .update file...proceeding to install patch "
call :patchInstall
) else (
@echo "no patch file...proceeding"
)

cd %~dp0
IF "%1"=="-debug" (
jre26\bin\java --enable-native-access=ALL-UNNAMED -D"java.util.logging.config.file=bslogging.properties" -cp "custom\*;dist\*" bsmf.MainFrame %ARGS%
) else (
start jre26\bin\javaw --enable-native-access=ALL-UNNAMED -D"java.util.logging.config.file=bslogging.properties" -cp "custom\*;dist\*" bsmf.MainFrame %ARGS%
)

goto :eof

:patchInstall
@echo "%mydate% patch trigger found...%PATCHDIR%" >>patchlog.txt
if exist %PATCHDIR%\dist (
   xcopy %PATCHDIR%\dist dist /E /I /Y /Q 2>&1
   @echo "%mydate% copying daemon-erp.jar to dist folder" >>patchlog.txt
) 
if exist %PATCHDIR%\.patch (
   set /P PATCHVER=<%PATCHDIR%\.patch
   copy %PATCHDIR%\.patch .patch 2>&1
   @echo "%mydate% copying .patch file ...patch version = %PATCHVER%" >>patchlog.txt
) 
if exist %PATCHDIR%\jasper (
   xcopy %PATCHDIR%\jasper jasper /E /I /Y /Q 2>&1
   @echo "%mydate% copying jasper folder content" >>patchlog.txt
) 
if exist %PATCHDIR%\zebra (
   xcopy %PATCHDIR%\zebra zebra /E /I /Y /Q 2>&1
   @echo "%mydate% copying zebra folder content" >>patchlog.txt
) 
if exist %PATCHDIR%\maps (
   xcopy %PATCHDIR%\maps edi\maps /E /I /Y /Q 2>&1
   @echo "%mydate% copying edi maps folder content" >>patchlog.txt
) 
@echo "%mydate% done with patchInstall...deleting .update file" >>patchlog.txt
del /F /Q .update
exit /b




