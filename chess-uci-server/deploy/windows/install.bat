@echo off
setlocal enabledelayedexpansion
REM Chess UCI Server - Windows Installation Script
echo.
echo   Chess UCI Server - Windows Installer
echo   =====================================
echo.

REM ── Step 1: Check Python ────────────────────────────────────────

python --version >nul 2>&1
if %errorlevel% neq 0 (
    echo   ERROR: Python is not installed or not in PATH.
    echo   Download Python from https://www.python.org/downloads/
    echo   Make sure to check "Add Python to PATH" during installation.
    echo.
    pause
    exit /b 1
)

for /f "tokens=2" %%i in ('python --version 2^>^&1') do set PYVER=%%i
echo   [1/4] Python %PYVER% .............. OK

REM ── Step 2: Install dependencies ────────────────────────────────

set DEP_OK=0
set DEP_FAIL=0
set MISSING_DEPS=

REM Try installing all at once first (fastest path)
pip install -q -r "%~dp0requirements.txt" >nul 2>&1
if %errorlevel% equ 0 (
    echo   [2/4] Dependencies ................ OK
    goto :deps_done
)

REM Bulk install failed — check each dependency individually
for %%d in (qrcode zeroconf miniupnpc psutil) do (
    python -c "import %%d" >nul 2>&1
    if errorlevel 1 (
        pip install -q %%d >nul 2>&1
        if errorlevel 1 (
            set /a DEP_FAIL+=1
            set "MISSING_DEPS=!MISSING_DEPS! %%d"
        ) else (
            set /a DEP_OK+=1
        )
    ) else (
        set /a DEP_OK+=1
    )
)

if %DEP_FAIL% equ 0 (
    echo   [2/4] Dependencies ................ OK
) else (
    echo   [2/4] Dependencies ................ PARTIAL
    echo         Failed to install:%MISSING_DEPS%
    echo         Features affected:
    for %%d in (%MISSING_DEPS%) do (
        if "%%d"=="qrcode" echo           - qrcode: QR pairing display unavailable
        if "%%d"=="zeroconf" echo           - zeroconf: mDNS auto-discovery disabled
        if "%%d"=="miniupnpc" echo           - miniupnpc: UPnP port mapping disabled
    )
    echo         Install manually: pip install%MISSING_DEPS%
)

:deps_done

REM ── Step 3: Generate config ─────────────────────────────────────

if not exist "%~dp0config.json" (
    python -c "import json, pathlib, runpy, secrets, sys; root=pathlib.Path(sys.argv[1]); cfg=json.loads((root/'example_config.json').read_text()); cfg['auth_token']=cfg.get('auth_token') or secrets.token_hex(16); cfg['auth_method']='token'; runpy.run_path(str(root/'chess.py'))['write_private_json'](cfg, root/'config.json')" "%~dp0."
    if errorlevel 1 exit /b 1
    echo   [3/4] Config generated ............ OK
) else (
    echo   [3/4] Config exists ............... OK ^(kept existing^)
)

REM ── Check for engines ───────────────────────────────────────────

set ENGINE_COUNT=0
for %%f in ("%~dp0engines\*.exe") do set /a ENGINE_COUNT+=1

if %ENGINE_COUNT% equ 0 (
    echo.
    echo   NOTE: No engines found in engines\
    echo   Place your UCI engine .exe files there before starting.
    echo   Download Stockfish from: https://stockfishchess.org/download/
)

REM ── Step 4: Connectivity ────────────────────────────────────────

REM Read base_port from config (pass path via sys.argv to avoid backslash issues)
for /f %%p in ('python -c "import json,sys; f=open(sys.argv[1]); print(json.load(f).get('base_port',9998))" "%~dp0config.json" 2^>nul') do set BASE_PORT=%%p
if not defined BASE_PORT set BASE_PORT=9998

echo.
echo   [4/4] Connectivity
echo   How will clients connect?
echo     1^) LAN only     - mDNS auto-discovery, private addresses only ^(default^)
echo     2^) Internet     - Opens port %BASE_PORT% here and on the router; uses TLS and a token
echo     3^) Relay mode    - No port forwarding needed
set /p CONN_CHOICE="  Select [1]: "
if not defined CONN_CHOICE set CONN_CHOICE=1

if "!CONN_CHOICE!"=="2" (
    python -c "import json, pathlib, runpy, sys; root=pathlib.Path(sys.argv[1]); path=root/'config.json'; cfg=json.loads(path.read_text(encoding='utf-8')); server=runpy.run_path(str(root/'chess.py')); server['allow_internet_clients'](cfg, str(root/'certs')); server['write_private_json'](cfg, path)" "%~dp0."
    if errorlevel 1 (
        echo   ERROR: could not create a TLS certificate. Install OpenSSL and run install.bat again.
        echo   Using LAN-only access.
        goto :conn_lan
    )
    echo   Opening port %BASE_PORT% in Windows Firewall...
    netsh advfirewall firewall add rule name="Chess UCI Server" dir=in action=allow protocol=TCP localport=%BASE_PORT% >nul 2>&1
    if !errorlevel! equ 0 (
        echo   Firewall rule added for port %BASE_PORT%
    ) else (
        echo   WARNING: Failed to add firewall rule.
        echo   Try running this installer as Administrator.
    )
    echo   [4/4] Firewall ...................... OK
    goto :conn_done
)

if "!CONN_CHOICE!"=="3" goto :do_relay
goto :conn_lan

:do_relay
set RELAY_URL=spacetosurf.com
set /p RELAY_URL="  Relay server URL [spacetosurf.com]: "
if "!RELAY_URL!"=="" set RELAY_URL=spacetosurf.com
set RELAY_PORT=19000
set /p RELAY_PORT="  Relay port [19000]: "
if "!RELAY_PORT!"=="" set RELAY_PORT=19000

python -c "import json, pathlib, runpy, secrets, sys; root=pathlib.Path(sys.argv[1]); path=root/'config.json'; cfg=json.loads(path.read_text(encoding='utf-8')); port=int(sys.argv[3]); assert 1 <= port <= 65535, 'Relay port must be in 1..65535'; cfg.update(relay_server_url=sys.argv[2],relay_server_port=port,enable_upnp=False,enable_single_port=True); secret=cfg.get('server_secret',''); cfg['server_secret']=secret if len(secret)>=32 else secrets.token_hex(32); runpy.run_path(str(root/'chess.py'))['write_private_json'](cfg,path)" "%~dp0." "!RELAY_URL!" "!RELAY_PORT!"
if errorlevel 1 exit /b 1
python -c "import json, pathlib, runpy, sys; root=pathlib.Path(sys.argv[1]); path=root/'config.json'; cfg=json.loads(path.read_text(encoding='utf-8')); server=runpy.run_path(str(root/'chess.py')); removed=server['restrict_to_lan'](cfg); server['write_private_json'](cfg, path); print('  Removed public addresses from the trusted list: '+', '.join(removed)) if removed else None" "%~dp0."
if errorlevel 1 exit /b 1
echo   [4/4] Relay mode .................... OK
goto :conn_done

:conn_lan
REM A kept config.json may come from an older version or an earlier choice of
REM Internet access, so make it match the choice.
python -c "import json, pathlib, runpy, sys; root=pathlib.Path(sys.argv[1]); path=root/'config.json'; cfg=json.loads(path.read_text(encoding='utf-8')); server=runpy.run_path(str(root/'chess.py')); removed=server['restrict_to_lan'](cfg); server['write_private_json'](cfg, path); print('  Removed public addresses from the trusted list: '+', '.join(removed)) if removed else None" "%~dp0."
if errorlevel 1 exit /b 1
echo   [4/4] LAN mode ...................... OK

:conn_done

REM ── Done ────────────────────────────────────────────────────────

echo.
echo   ===========================================
echo   Installation complete^!
echo   ===========================================
echo.

set /p START_NOW="  Start server now with QR pairing? [Y/n] "
if /i "!START_NOW!"=="n" (
    echo.
    echo   To start later, run:
    echo     cd %~dp0
    echo     python chess.py --pair
    echo.
    echo   Or use the interactive setup wizard:
    echo     python chess.py --setup
    echo.
    pause
    exit /b 0
)

echo.
echo   Starting server with QR pairing...
echo.
cd /d "%~dp0"
python chess.py --pair
