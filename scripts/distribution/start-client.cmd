@echo off
setlocal
powershell.exe -NoLogo -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\launch.ps1" -Mode Client %*
set "CHAT_EXIT=%ERRORLEVEL%"
if not "%CHAT_EXIT%"=="0" pause
exit /b %CHAT_EXIT%
