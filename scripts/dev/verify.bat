@echo off
setlocal
rem Verify the development instance: SQLite integrity and baseline master data.
set "SCRIPT_DIR=%~dp0"
for %%I in ("%SCRIPT_DIR%..\..") do set "ROOT=%%~fI"

set "JAR=%ROOT%\target\daemon-erp.jar"
if not exist "%JAR%" (
    echo [ERROR] %JAR% not found. Run scripts\dev\build.bat first.
    exit /b 2
)
if not defined DAEMON_ERP_INSTANCE set "DAEMON_ERP_INSTANCE=%ROOT%\dev\instance"

cd /d "%ROOT%"
java -Ddaemon.erp.root="%ROOT%" -cp "%JAR%;%ROOT%\target\lib\*" com.daemon.erp.dev.DevInstanceManager verify --instance "%DAEMON_ERP_INSTANCE%" %*
exit /b %errorlevel%
