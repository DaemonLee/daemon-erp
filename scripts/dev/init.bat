@echo off
setlocal
rem Create the safe development instance. Never overwrites an existing instance.
set "SCRIPT_DIR=%~dp0"
for %%I in ("%SCRIPT_DIR%..\..") do set "ROOT=%%~fI"

set "JAR=%ROOT%\target\daemon-erp.jar"
if not exist "%JAR%" (
    echo [DaemonERP] %JAR% not found. Building first...
    call "%SCRIPT_DIR%build.bat" -DskipTests
    if errorlevel 1 exit /b %errorlevel%
)

if not defined DAEMON_ERP_INSTANCE set "DAEMON_ERP_INSTANCE=%ROOT%\dev\instance"
if not defined DAEMON_ERP_LANG set "DAEMON_ERP_LANG=en"

cd /d "%ROOT%"
java -Ddaemon.erp.root="%ROOT%" -cp "%JAR%;%ROOT%\target\lib\*" com.daemon.erp.dev.DevInstanceManager init --lang "%DAEMON_ERP_LANG%" --instance "%DAEMON_ERP_INSTANCE%" %*
exit /b %errorlevel%
