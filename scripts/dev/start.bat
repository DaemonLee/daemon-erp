@echo off
setlocal
rem Start the native Swing application from the development instance directory.
set "SCRIPT_DIR=%~dp0"
for %%I in ("%SCRIPT_DIR%..\..") do set "ROOT=%%~fI"

if not defined DAEMON_ERP_INSTANCE set "DAEMON_ERP_INSTANCE=%ROOT%\dev\instance"
set "JAR=%ROOT%\target\daemon-erp.jar"

if not exist "%JAR%" (
    echo [ERROR] %JAR% not found. Run scripts\dev\build.bat first.
    exit /b 2
)
if not exist "%DAEMON_ERP_INSTANCE%\bs.cfg" (
    echo [ERROR] bs.cfg not found in %DAEMON_ERP_INSTANCE%
    echo         Run scripts\dev\init.bat first.
    exit /b 2
)

cd /d "%DAEMON_ERP_INSTANCE%"
echo [DaemonERP] Working directory: %DAEMON_ERP_INSTANCE%
java -Djava.awt.headless=false -Djava.util.logging.config.file=bslogging.properties ^
  -Ddaemon.erp.root="%ROOT%" -Ddaemon.erp.instance="%DAEMON_ERP_INSTANCE%" ^
  -cp "%JAR%;%ROOT%\target\lib\*" com.daemon.erp.dev.DaemonErpLauncher %*
exit /b %errorlevel%
