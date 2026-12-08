@echo off
REM YunShan local stack stopper (ASCII only)
setlocal
set ROOT=D:\xxxxxxxxxxxxxxxxxx

echo [1/3] Stop backend (port 8080) ...
for /f "tokens=5" %%p in ('netstat -ano ^| findstr ":8080" ^| findstr "LISTENING"') do taskkill /F /PID %%p >nul 2>&1

echo [2/3] Stop nginx ...
taskkill /F /IM nginx.exe >nul 2>&1

echo [3/3] Stop redis (optional, data is memory-only) ...
taskkill /F /IM redis-server.exe >nul 2>&1

echo Done.
endlocal
