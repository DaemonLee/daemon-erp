@echo off
rem -if, -of, -id, -od, -m, -x
set javapath=C:\DaemonERP\jre17\bin
%javapath%\java -cp ".;c:\bs\daemon-erp\scripts\test;c:\bs\daemon-erp\dist\*" com.blueseer.edi.EDIbs %*
