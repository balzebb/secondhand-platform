@echo off
setlocal
cd /d "%~dp0"

echo ============================================
echo   secondhand-platform one-click startup
echo ============================================
echo.

echo [1/4] Starting MySQL on 127.0.0.1:3307 ...
start "MySQL-3307" "C:\Program Files\MySQL\MySQL Server 8.0\bin\mysqld.exe" --no-defaults --basedir="C:\Program Files\MySQL\MySQL Server 8.0" --datadir="C:\secondhand-env\mysql-data" --port=3307 --bind-address=127.0.0.1 --mysqlx=0 --log-error="C:\secondhand-env\mysql-3307.err"

echo [*] Waiting for MySQL to be ready ...
set /a tries=0
:wait_mysql
set /a tries+=1
if %tries% gtr 60 (
    echo [ERROR] MySQL did not become ready in 60s. Check the MySQL-3307 window.
    pause
    exit /b 1
)
"C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe" -h 127.0.0.1 -P 3307 -u root --skip-password -e "SELECT 1" >nul 2>&1
if errorlevel 1 (
    ping -n 2 127.0.0.1 >nul
    goto wait_mysql
)
echo [2/4] MySQL ready.

set "JAVA_HOME=C:\Program Files\Java\jdk-21"
set "SECONDHAND_DB_URL=jdbc:mysql://127.0.0.1:3307/campus_secondhand?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai"
set "SECONDHAND_DB_USER=secondhand_app"
set /p SECONDHAND_DB_PASSWORD=<"C:\secondhand-env\db-password.txt"
set "SECONDHAND_INSTANCE_DATA_DIRECTORY=C:\secondhand-env\mysql-data"
set "SECONDHAND_UPLOAD_DIRECTORY=C:\secondhand-env\runtime\product-images"
set "SECONDHAND_EVIDENCE_DIRECTORY=C:\secondhand-env\runtime\private-evidence"
if not exist "%SECONDHAND_UPLOAD_DIRECTORY%" mkdir "%SECONDHAND_UPLOAD_DIRECTORY%"
if not exist "%SECONDHAND_EVIDENCE_DIRECTORY%" mkdir "%SECONDHAND_EVIDENCE_DIRECTORY%"

echo [3/4] Starting backend on 127.0.0.1:48080 ...
start "Backend-48080" "%JAVA_HOME%\bin\java.exe" -jar "server\target\secondhand-backend-1.0.0.jar" --spring.flyway.enabled=true --spring.flyway.target=6 --server.address=127.0.0.1

echo [4/4] Starting frontends ...
start "web-app-5173" cmd /k "cd /d C:\Users\78613\secondhand-platform\web-app && pnpm dev"
start "admin-web-5174" cmd /k "cd /d C:\Users\78613\secondhand-platform\admin-web && pnpm dev"

echo.
echo All started:
echo   MySQL      127.0.0.1:3307
echo   Backend    127.0.0.1:48080
echo   web-app    http://127.0.0.1:5173
echo   admin-web  http://127.0.0.1:5174  (admin / see C:\secondhand-env\admin-initial-password.txt)
echo.
echo Close a window to stop that service. Or run stop-all.bat.
echo.
pause
endlocal
