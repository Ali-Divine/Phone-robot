@echo off
title Phone Robot AI Server
cd /d "%~dp0"
echo Starting Phone Robot AI Server...
python -m server
if %ERRORLEVEL% NEQ 0 (
    echo.
    echo Server exited with an error. Check server/.env configuration.
)
pause
