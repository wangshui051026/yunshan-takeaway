@echo off
REM Reset yunshan demo database to pristine state (ASCII only)
REM WARNING: drops all 15 tables and reloads demo data. Test runs pollute the DB - use this before a show.
setlocal
set ROOT=D:\xxxxxxxxxxxxxxxxxx
set PROJ=%ROOT%\yunshan-takeaway
set MYSQL="C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe"

echo Resetting database yunshan ...
%MYSQL% -uroot -p123456 --default-character-set=utf8mb4 < "%PROJ%\yunshan-backend\src\main\resources\db\schema.sql"
if errorlevel 1 goto fail
%MYSQL% -uroot -p123456 --default-character-set=utf8mb4 yunshan < "%PROJ%\yunshan-backend\src\main\resources\db\demo_data.sql"
if errorlevel 1 goto fail

echo OK: 15 tables + demo data restored.
goto end

:fail
echo FAILED: check mysql client path and password in this script.

:end
endlocal
