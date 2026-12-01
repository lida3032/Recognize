@echo off
rem One-click launcher: starts backend on 8080 if it is not running, then the desktop app.
rem The app stays in the tray after this window closes.
cd /d "%~dp0"
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0..\scripts\start-all.ps1"
if errorlevel 1 (
  echo.
  echo 启动失败，原因见上方提示。
  pause
  exit /b 1
)
exit
