@echo off


@echo "DaemonERP PATCH NOTE: this patch is applicable to Version 1.0.0" 

@echo ""
@echo ""

@echo "DaemonERP PATCH NOTE:  cd to current directory"
cd %~dp0

@echo "DaemonERP PATCH NOTE:  Check if daemon-erp patch directory structure is correct"
set result=false
set a=%~dp0
set b=daemon-erp\\patches\\
echo "%a%" | FINDSTR /I /C:"%b%" && (set result=true)

if "%result%" == "true" (
@echo "DaemonERP PATCH NOTE:  DaemonERP directory structure is correct...continuing"
) else (
@echo "DaemonERP PATCH NOTE:  daemon-erp patch structure is incorrect...exiting"
@echo "DaemonERP PATCH NOTE:  patch must be unzipped and placed in daemon-erp\patches folder as daemon-erp\patches\<newpatchdir>"
exit
)


@echo "DaemonERP PATCH NOTE:  copying jasper directory to installation folder"
copy %~dp0\jasper ..\..\jasper
@echo "DaemonERP PATCH NOTE:  copying zebra directory to installation folder"
copy %~dp0\zebra ..\..\zebra
@echo "DaemonERP PATCH NOTE:  copying jar to dist folder"
copy %~dp0\daemon-erp.jar ..\..\dist\
@echo "DaemonERP PATCH NOTE:  copying .patch file to root folder"
copy %~dp0\.patch ..\..\


@echo "DaemonERP PATCH NOTE:  executing sql schema updates"

if "%computername%" == "CLTSLCDXM0G2" (
@echo "DaemonERP PATCH NOTE:  work around for group policy bs"
c:\NGCSof~1\sqlite\sqlite3.exe ..\..\data\bsdb.db <.patchsqliteV43
) else (
..\..\data\sqlite3.exe ..\..\data\bsdb.db <.patchsqliteV43
)


@echo "DaemonERP PATCH NOTE:  done"
