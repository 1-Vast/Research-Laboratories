@echo off
setlocal
chcp 65001 >nul
cd /d "%~dp0"
where javac.exe >nul 2>&1 || goto :missing
where npm.cmd >nul 2>&1 || goto :missing
powershell.exe -NoProfile -Command "$busy = [Net.NetworkInformation.IPGlobalProperties]::GetIPGlobalProperties().GetActiveTcpListeners().Port | Where-Object { $_ -in 8080,5173 } | Sort-Object -Unique; if ($busy) { Write-Host ('Port already in use: ' + ($busy -join ', ')); exit 1 }"
if errorlevel 1 (
    echo 请先关闭占用 8080 或 5173 端口的服务，再重新启动。
    goto :failed
)
cd frontend
if not exist "node_modules\.bin\vite.cmd" (
    call npm.cmd ci
    if errorlevel 1 goto :failed
)
set "SPRING_PROFILES_ACTIVE=dev"
set "SERVER_ADDRESS=127.0.0.1"
set "SERVER_PORT=8080"
start "LabFlow Backend" /D "%~dp0backend" cmd.exe /k "mvnw.cmd spring-boot:run"
echo 正在等待后端启动。首次运行需要下载依赖，请保留两个窗口。
powershell.exe -NoProfile -Command "for ($i=0; $i -lt 150; $i++) { try { if ((Invoke-RestMethod -Uri http://127.0.0.1:8080/actuator/health -TimeoutSec 2).status -eq 'UP') { exit 0 } } catch {} Start-Sleep -Seconds 2 }; exit 1"
if errorlevel 1 (
    echo 后端尚未就绪，请检查 LabFlow Backend 窗口的日志。后端就绪后可在 frontend 目录运行 npm run dev。
    goto :failed
)
call npm.cmd run dev -- --strictPort --open
if errorlevel 1 goto :failed
exit /b 0

:missing
echo 请先安装 JDK 17 和 Node.js 20 或更高版本，并检查 PATH。
:failed
pause
exit /b 1
