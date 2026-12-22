@echo off
rem Runs all backend tests against the test database. Results go to logs\tests.log.
cd /d "%~dp0..\backend"
if not exist ..\logs mkdir ..\logs
call mvn -B test > ..\logs\tests.log 2>&1
echo Finished with exit code %errorlevel% >> ..\logs\tests.log
