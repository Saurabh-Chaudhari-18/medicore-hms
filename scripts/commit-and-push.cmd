@echo off
rem Commits the project and pushes it to GitHub, using the message in scripts\commit-message.txt.
rem Output goes to logs\git.log.
cd /d "%~dp0.."
if not exist logs mkdir logs
(
  git add backend frontend scripts docker deploy README.md .gitignore .gitattributes docker-compose.yml
  git commit -F scripts\commit-message.txt
  git push
  git log --oneline -4
  git status --short
) > logs\git.log 2>&1
echo Finished with exit code %errorlevel% >> logs\git.log
