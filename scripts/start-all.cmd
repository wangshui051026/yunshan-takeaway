@echo off
REM YunShan local stack starter (ASCII only to avoid encoding issues)
setlocal
set ROOT=D:\xxxxxxxxxxxxxxxxxx
set PROJ=%ROOT%\yunshan-takeaway

echo [1/5] Redis ...
start "Redis Server" /D "%ROOT%\redis" redis-server.exe redis.windows.conf
timeout /t 2 >nul

echo [2/5] Nginx (project conf) ...
if not exist "%PROJ%\nginx\temp" mkdir "%PROJ%\nginx\temp"
if not exist "%PROJ%\nginx\logs" mkdir "%PROJ%\nginx\logs"
if not exist "%PROJ%\uploads\dish" mkdir "%PROJ%\uploads\dish"
if not exist "%PROJ%\uploads\setmeal" mkdir "%PROJ%\uploads\setmeal"
tasklist /fi "imagename eq nginx.exe" | find /i "nginx.exe" >nul
if errorlevel 1 (
    start "" /D "%PROJ%\nginx" "%ROOT%\nginx-1.22.1\nginx.exe" -p "%PROJ%\nginx/" -c "%PROJ%\nginx\nginx.conf"
) else (
    echo     nginx already running
)

echo [3/5] Backend ...
cd /d "%PROJ%\yunshan-backend"
start "YunShan Backend" cmd /c "set JAVA_HOME=%ROOT%\jdk8&& mvn spring-boot:run"

echo [4/5] Shop web (8081) ...
if exist "%PROJ%\yunshan-shop-web\node_modules" (
    start "YunShan Shop Web" /D "%PROJ%\yunshan-shop-web" cmd /c "npm run serve"
) else (
    echo     skipped: run "npm install --cache .npm-cache" in yunshan-shop-web first
)

echo [5/5] Admin web (8082) ...
if exist "%PROJ%\yunshan-admin-web\node_modules" (
    start "YunShan Admin Web" /D "%PROJ%\yunshan-admin-web" cmd /c "npm run serve"
) else (
    echo     skipped: run "npm install --cache .npm-cache" in yunshan-admin-web first
)

echo Done. Ports: 8080 backend / 80 nginx / 8081 shop / 8082 admin
endlocal
