@echo off
rem Brings this copy up to the version Claude prepared (logs\update.bundle), then pushes it to GitHub.
rem Only use it when Claude says so: it replaces uncommitted changes to files that are in the project.
rem Untracked files you added yourself (and anything in logs\) are left alone. Output: logs\update.log.
cd /d "%~dp0.."
if not exist logs mkdir logs
(
  git fetch logs\update.bundle integration:refs/remotes/bundle/integration --force
  git fetch logs\update.bundle "refs/tags/*:refs/tags/*"
  git merge-base --is-ancestor HEAD bundle/integration && echo The update follows on from this copy.
  git reset --hard bundle/integration
  git push origin HEAD:main
  git push origin --tags
  git log --oneline -6
  git status --short
) > logs\update.log 2>&1
echo Finished with exit code %errorlevel% >> logs\update.log
