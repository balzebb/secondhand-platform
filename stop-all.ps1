$ErrorActionPreference = 'SilentlyContinue'

Write-Host 'Stopping MySQL (3307)...'
& 'C:\Program Files\MySQL\MySQL Server 8.0\bin\mysqladmin.exe' -h 127.0.0.1 -P 3307 -u root --skip-password shutdown

Write-Host 'Stopping backend and frontends...'

# Backend java (jar path is unique to this project)
Get-CimInstance Win32_Process -Filter "Name='java.exe'" |
    Where-Object { $_.CommandLine -like '*secondhand-backend-1.0.0.jar*' } |
    ForEach-Object { & taskkill /PID $_.ProcessId /T /F 2>$null }

# Frontend cmd windows (tree-kill also stops pnpm + vite node)
Get-CimInstance Win32_Process -Filter "Name='cmd.exe'" |
    Where-Object { $_.CommandLine -like '*secondhand-platform\web-app*' -or $_.CommandLine -like '*secondhand-platform\admin-web*' } |
    ForEach-Object { & taskkill /PID $_.ProcessId /T /F 2>$null }

Write-Host 'Done.'
