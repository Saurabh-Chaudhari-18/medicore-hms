@echo off
rem Starts the whole MediCore system in Docker: database, backend and web app.
rem The first run builds the images and takes a few minutes; later runs take seconds.
rem Output goes to logs\docker.log. When it says "Started", open http://localhost:3000
cd /d "%~dp0.."
if not exist logs mkdir logs
rem Stop the development copies first, if they are running, so ports 3000 and 8080 are free.
for /f "tokens=5" %%p in ('netstat -ano ^| findstr /r /c:":3000 .*LISTENING"') do taskkill /PID %%p /F >nul 2>&1
for /f "tokens=5" %%p in ('netstat -ano ^| findstr /r /c:":8080 .*LISTENING"') do taskkill /PID %%p /F >nul 2>&1
docker compose up -d --build > logs\docker.log 2>&1
echo Finished with exit code %errorlevel% >> logs\docker.log
docker compose ps >> logs\docker.log 2>&1
echo Started. Open http://localhost:3000 >> logs\docker.log
