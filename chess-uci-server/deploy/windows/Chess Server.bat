@echo off
REM Opens the window that manages the server
cd /d "%~dp0"
where pythonw >nul 2>&1 || (
    echo Python was not found. Run install.bat first.
    pause
    exit /b 1
)
start "" pythonw "%~dp0chess.py" window
