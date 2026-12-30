@echo off
rem Makes Register and seal the default screen design for everyone who uses this copy of MediCore.
rem It writes NEXT_PUBLIC_UI_THEME=register into frontend\.env.local (other lines there are kept).
rem Restart the web app afterwards. A browser that chose a design on My account keeps its own choice.
cd /d "%~dp0.."
powershell -NoProfile -Command "$f='frontend\.env.local'; $l=@(); if (Test-Path $f) { $l=@(Get-Content $f | Where-Object { $_ -notmatch '^NEXT_PUBLIC_UI_THEME=' }) }; $l += 'NEXT_PUBLIC_UI_THEME=register'; Set-Content -Path $f -Value $l -Encoding ascii"
echo.
echo The default design is now: Register and seal.
echo Restart the web app (start-frontend.cmd, or Run in IntelliJ) to see it.
echo For Docker, put UI_THEME=register in the .env file next to docker-compose.yml and rebuild.
echo.
pause
