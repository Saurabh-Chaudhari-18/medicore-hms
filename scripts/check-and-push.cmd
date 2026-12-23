@echo off
rem Compiles the backend, its tests included (without running them), and only if that works
rem commits and pushes to GitHub with the message in scripts\commit-message.txt.
rem Output goes to logs\git.log.
cd /d "%~dp0.."
if not exist logs mkdir logs
echo Compiling the backend... > logs\git.log
pushd backend
call mvn -B -q -DskipTests package >> ..\logs\git.log 2>&1
set BUILD=%errorlevel%
popd
if not "%BUILD%"=="0" (
  echo BUILD FAILED, nothing committed. >> logs\git.log
  echo Finished with exit code %BUILD% >> logs\git.log
  exit /b %BUILD%
)
echo Build OK >> logs\git.log
(
  git add backend frontend scripts docker deploy README.md .gitignore .gitattributes docker-compose.yml
  git commit -F scripts\commit-message.txt
  git push
  git log --oneline -4
  git status --short
) >> logs\git.log 2>&1
echo Finished with exit code %errorlevel% >> logs\git.log
