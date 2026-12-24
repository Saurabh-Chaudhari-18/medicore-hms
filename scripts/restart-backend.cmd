@echo off
rem Restarts the MediCore backend against the PostgreSQL installed on this PC (port 5432): stops whatever serves port 8080,
rem then starts the backend in its own window. Output is also written to logs\backend.log.
cd /d "%~dp0.."
if not exist logs mkdir logs
if exist logs\backend.log del logs\backend.log
for /f "tokens=5" %%p in ('netstat -ano ^| findstr /r /c:":8080 .*LISTENING"') do taskkill /PID %%p /F >nul 2>&1
set DB_URL=jdbc:postgresql://localhost:5432/medicore
start "MediCore backend" /D "%~dp0..\backend" powershell -NoExit -Command "mvn spring-boot:run 2>&1 | ForEach-Object { $_; Add-Content -Path ..\logs\backend.log -Value $_ -Encoding UTF8 }"
