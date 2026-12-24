@echo off
rem Runs all backend tests against the medicore_test database on this PC (port 5432). Results go to logs\tests.log.
cd /d "%~dp0..\backend"
if not exist ..\logs mkdir ..\logs
set TEST_DB_URL=jdbc:postgresql://localhost:5432/medicore_test
call mvn -B test > ..\logs\tests.log 2>&1
echo Finished with exit code %errorlevel% >> ..\logs\tests.log
