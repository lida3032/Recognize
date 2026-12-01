# 启动「我在识别」桌面端（后台常驻，按 Ctrl+1 框选）
# 用法：powershell -ExecutionPolicy Bypass -File .\scripts\start-desktop.ps1

$ErrorActionPreference = 'Stop'

$root = Split-Path -Parent $PSScriptRoot
$exe = Join-Path $root 'desktop\node_modules\electron\dist\electron.exe'
$work = Join-Path $root 'desktop'

if (-not (Test-Path $exe)) {
    Write-Error "找不到 Electron：$exe`n请先在 desktop 目录执行 npm install"
}

# 先杀掉已在运行的实例，避免重复注册热键
Get-Process electron -ErrorAction SilentlyContinue | Stop-Process -Force
Start-Sleep -Seconds 1

Start-Process -FilePath $exe -ArgumentList '.' -WorkingDirectory $work

Start-Sleep -Seconds 3
$log = Join-Path $work 'app.log'
if (Test-Path $log) {
    Write-Host '已启动，最近日志：'
    Get-Content $log -Encoding utf8 -Tail 3
} else {
    Write-Host '已启动（日志文件尚未生成）'
}
