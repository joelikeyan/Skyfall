@echo off
setlocal
cd /d "%~dp0"
if exist "runtime\bin\javaw.exe" (
  start "" "runtime\bin\javaw.exe" -cp "lib\*" skyfall.WindowsKt
) else (
  start "" javaw.exe -cp "lib\*" skyfall.WindowsKt
)
