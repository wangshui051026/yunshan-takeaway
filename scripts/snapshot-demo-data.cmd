@echo off
REM Snapshot demo data before a show (ASCII only)
setlocal
set ROOT=D:\xxxxxxxxxxxxxxxxxx
set PROJ=%ROOT%\yunshan-takeaway
set OUT=%PROJ%\docs\snapshot

if not exist "%OUT%" mkdir "%OUT%"

"C:\Program Files\MySQL\MySQL Server 8.0\bin\mysqldump.exe" -uroot -p123456 --default-character-set=utf8mb4 --single-transaction --routines --triggers yunshan > "%OUT%\yunshan-demo.sql"

if errorlevel 1 (
    echo FAILED: mysqldump error
) else (
    echo OK: %OUT%\yunshan-demo.sql
)
endlocal
