@echo off
rem Stops the whole MediCore system in Docker. The database keeps its data.
cd /d "%~dp0.."
if not exist logs mkdir logs
docker compose down > logs\docker.log 2>&1
echo Finished with exit code %errorlevel% >> logs\docker.log
