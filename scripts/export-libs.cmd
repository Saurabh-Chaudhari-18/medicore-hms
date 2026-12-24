@echo off
rem Copies the backend's libraries into logs\libs, so the code can be compiled and tested outside
rem this PC (Claude's workspace has no access to Maven Central). Output goes to logs\libs.log.
cd /d "%~dp0..\backend"
if not exist ..\logs mkdir ..\logs
call mvn -B dependency:copy-dependencies -DoutputDirectory=..\logs\libs > ..\logs\libs.log 2>&1
echo Finished with exit code %errorlevel% >> ..\logs\libs.log
