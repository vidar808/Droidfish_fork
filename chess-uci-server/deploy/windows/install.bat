@echo off
setlocal
REM Chess UCI Server - Windows installation
REM
REM Installs the Python packages, then opens a window to set up and manage the
REM server. With options it runs "chess.py up" here instead, which does the same
REM without a window, e.g.: install.bat --yes --connect tailscale
REM Run it again at any time: it keeps the configuration.
cd /d "%~dp0"

echo.
echo   Chess UCI Server
echo   ================

python -c "import sys; sys.exit(sys.version_info < (3, 9))" >nul 2>&1
if errorlevel 1 (
    echo   ERROR: Python 3.9 or newer is needed. Install it, for example with:
    echo     winget install Python.Python.3.13
    echo   or from https://www.python.org/downloads/ ^(tick "Add Python to PATH"^),
    echo   then open a new window and run this again.
    set RESULT=1
    goto :end
)

REM Packages one at a time: one that cannot be installed must not block the others
for %%p in (qrcode zeroconf psutil cryptography miniupnpc) do call :package %%p

if not "%~1"=="" goto :console
python -c "import tkinter" >nul 2>&1 || goto :console
where pythonw >nul 2>&1 || goto :console

REM A Start menu entry to open the window later
set "HERE=%~dp0"
powershell -NoProfile -Command "$s=(New-Object -ComObject WScript.Shell).CreateShortcut([Environment]::GetFolderPath('Programs')+'\Chess Server.lnk'); $s.TargetPath=(Get-Command pythonw).Source; $s.Arguments='\"'+$env:HERE+'chess.py\" window'; $s.WorkingDirectory=$env:HERE; $s.IconLocation=$env:HERE+'chess-server.ico'; $s.Save()" >nul 2>&1
echo   Opening the server window. Find it later in the Start menu: Chess Server
start "" pythonw "%~dp0chess.py" window
exit /b 0

:console
python "%~dp0chess.py" up %*
set RESULT=%errorlevel%

:end
REM Keep a window opened by double-clicking, unless nobody is there
echo %* | findstr /i /c:"--yes" /c:"-y" /c:"--json" >nul || pause
exit /b %RESULT%

:package
python -c "import %1" >nul 2>&1 && exit /b 0
echo   Installing Python package %1...
REM miniupnpc only as a finished package: compiling it needs Visual Studio
python -m pip install -q --only-binary miniupnpc %1 >nul 2>&1 && exit /b 0
if "%1"=="qrcode" echo   Without qrcode there is no QR code; use the connection file
if "%1"=="zeroconf" echo   Without zeroconf the app cannot discover this server
if "%1"=="psutil" echo   Without psutil the server cannot be stopped by command
if "%1"=="cryptography" echo   Without cryptography, encryption needs OpenSSL or Git for Windows
if "%1"=="miniupnpc" echo   Without miniupnpc the router must be set up by hand, only for --connect open
exit /b 0
