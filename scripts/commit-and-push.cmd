@echo off
rem Commits the project and pushes it to GitHub. Output goes to logs\git.log.
cd /d "%~dp0.."
if not exist logs mkdir logs
(
  git add backend frontend scripts docker README.md .gitignore docker-compose.yml
  git commit -m "Redesign, owner dashboard, waiting-room screen, patient timeline, IPD, lab and pharmacy"
  git push
  git log --oneline -4
  git status --short
) > logs\git.log 2>&1
echo Finished with exit code %errorlevel% >> logs\git.log
