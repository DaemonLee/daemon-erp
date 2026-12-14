@echo off
setlocal
rem Backup and reset the development instance.
rem Non-interactive use requires --yes; interactive confirmation is handled by DevInstanceManager.
set "SCRIPT_DIR=%~dp0"
for %%I in ("%SCRIPT_DIR%..\..") do set "ROOT=%%~fI"

set "JAR=%ROOT%\target\daemon-erp.jar"
if not exist "%JAR%" (
    echo [ERROR] %JAR% not found. Run scripts\dev\build.bat first.
    exit /b 2
)
if not defined DAEMON_ERP_INSTANCE set "DAEMON_ERP_INSTANCE=%ROOT%\dev\instance"

cd /d "%ROOT%"
java -Ddaemon.erp.root="%ROOT%" -cp "%JAR%;%ROOT%\target\lib\*" com.daemon.erp.dev.DevInstanceManager reset --instance "%DAEMON_ERP_INSTANCE%" %*
exit /b %errorlevel%
