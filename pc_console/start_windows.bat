@echo off
setlocal EnableExtensions
rem MC02 PC Web Console one-click Windows launcher (pure ASCII comments for cmd compatibility)

cd /d "%~dp0"
set "PORT=8765"
set "HOST=127.0.0.1"
set "URL=http://%HOST%:%PORT%"

rem Check if port is already listening; if so, open browser directly
netstat -ano -p TCP 2>nul | findstr /R /C:":%PORT% .*LISTENING" >nul
if %ERRORLEVEL%==0 (
    echo [MC02] Console already listening on %URL%. Opening browser...
    start "" "%URL%"
    exit /b 0
)

set "PY_CMD="
where py >nul 2>nul
if %ERRORLEVEL%==0 (
    py -3 -c "import sys; assert sys.version_info >= (3, 8)" >nul 2>nul
    if %ERRORLEVEL%==0 set "PY_CMD=py -3"
)
if not defined PY_CMD (
    where python >nul 2>nul
    if %ERRORLEVEL%==0 (
        python -c "import sys; assert sys.version_info >= (3, 8)" >nul 2>nul
        if %ERRORLEVEL%==0 set "PY_CMD=python"
    )
)

if not defined PY_CMD (
    echo [ERROR] Python 3.8+ was not found in PATH.
    echo Please install Python 3.10+ from https://www.python.org/downloads/ and check "Add Python to PATH".
    pause
    exit /b 1
)

echo [MC02] Starting server with %PY_CMD% -m mc02_console %*
start "MC02 PC Web Console - DO NOT CLOSE" cmd /k "cd /d ""%~dp0"" && %PY_CMD% -m mc02_console --host %HOST% --port %PORT% --no-browser %*"

rem Poll up to 15 seconds until HTTP port is listening
set /a TRIES=0
:WAIT_LOOP
set /a TRIES+=1
netstat -ano -p TCP 2>nul | findstr /R /C:":%PORT% .*LISTENING" >nul
if %ERRORLEVEL%==0 (
    start "" "%URL%"
    exit /b 0
)
if %TRIES% GEQ 30 (
    echo [WARN] Server took longer than expected; opening %URL% anyway.
    start "" "%URL%"
    exit /b 0
)
timeout /t 1 /nobreak >nul
goto :WAIT_LOOP
