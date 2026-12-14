@echo off
setlocal
rem Build DaemonERP with Maven. Can be invoked from any directory.
set "SCRIPT_DIR=%~dp0"
for %%I in ("%SCRIPT_DIR%..\..") do set "ROOT=%%~fI"

where mvn >nul 2>nul
if errorlevel 1 (
    echo [ERROR] mvn not found. Install Maven 3.9+ and add it to PATH.
    exit /b 1
)

cd /d "%ROOT%"
echo [DaemonERP] Build directory: %ROOT%
call mvn -B clean package %*
exit /b %errorlevel%
