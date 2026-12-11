@echo off
setlocal
REM Reset demo data including W12 extension tables.
REM WARNING: drops and recreates all tables.
set PROJ=D:\xxxxxxxxxxxxxxxxxx\yunshan-takeaway
set MYSQL="C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe"

echo Resetting database yunshan ...

%MYSQL% -uroot --password=123456 --default-character-set=utf8mb4 < "%PROJ%\yunshan-backend\src\main\resources\db\schema.sql"
if errorlevel 1 goto fail

%MYSQL% -uroot --password=123456 --default-character-set=utf8mb4 yunshan < "%PROJ%\yunshan-backend\src\main\resources\db\schema-extension.sql"
if errorlevel 1 goto fail

REM Clear extension-table DATA. schema.sql drops and recreates the 16 base
REM tables, but extension tables use CREATE IF NOT EXISTS so their rows
REM survive. Stale dish_stock made the next test run fail with
REM "out of stock" - looked like a code bug, was a dirty database.
%MYSQL% -uroot --password=123456 --default-character-set=utf8mb4 yunshan < "%PROJ%\yunshan-backend\src\main\resources\db\reset-extension-data.sql"
if errorlevel 1 goto fail

%MYSQL% -uroot --password=123456 --default-character-set=utf8mb4 yunshan < "%PROJ%\yunshan-backend\src\main\resources\db\demo_data.sql"
if errorlevel 1 goto fail

echo OK: 33 tables + demo data restored
goto end

:fail
echo FAILED: check mysql path and password

:end
endlocal
