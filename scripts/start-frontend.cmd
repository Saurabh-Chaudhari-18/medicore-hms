@echo off
rem Starts the MediCore web app on port 3000 in its own window (stops an older copy first).
rem Output is also written to logs\frontend.log.
cd /d "%~dp0.."
if not exist logs mkdir logs
if exist logs\frontend.log del logs\frontend.log
for /f "tokens=5" %%p in ('netstat -ano ^| findstr /r /c:":3000 .*LISTENING"') do taskkill /PID %%p /F >nul 2>&1
start "MediCore web app" /D "%~dp0..\frontend" powershell -NoExit -Command "npm install --no-audit --no-fund; npm run dev 2>&1 | ForEach-Object { $_; Add-Content -Path ..\logs\frontend.log -Value $_ -Encoding UTF8 }"
