# 一键启动「我在识别」：后端(8080) + 桌面端（托盘常驻）
# 由 desktop\启动-我在识别.cmd 调用；单独用也行：
#   powershell -ExecutionPolicy Bypass -File .\scripts\start-all.ps1

$ErrorActionPreference = 'Stop'

$root = Split-Path -Parent $PSScriptRoot
$jdk = 'C:\Users\27276\AppData\Local\Programs\Microsoft\jdk-17.0.10.7-hotspot'
$java = Join-Path $jdk 'bin\java.exe'
$backendDir = Join-Path $root 'backend'
$jar = Join-Path $backendDir 'target\shibie-backend-0.0.1-SNAPSHOT.jar'
$desktopDir = Join-Path $root 'desktop'
$electron = Join-Path $desktopDir 'node_modules\electron\dist\electron.exe'
$outLog = Join-Path $backendDir 'run.log'
$errLog = Join-Path $backendDir 'run.log.err'

function Test-Backend {
    $conn = Get-NetTCPConnection -LocalPort 8080 -State Listen -ErrorAction SilentlyContinue | Select-Object -First 1
    return [bool]$conn
}

if (Test-Backend) {
    Write-Host '[1/3] 后端已在运行（8080），跳过启动'
} else {
    if (-not (Test-Path $java)) {
        throw "找不到 JDK 17：$java"
    }
    if (-not (Test-Path $jar)) {
        throw "找不到后端 jar：`n  $jar`n先在 backend 目录执行：mvn -DskipTests package"
    }
    Write-Host '[1/3] 启动后端 ...'
    Start-Process -FilePath $java -ArgumentList '-jar', $jar `
        -WorkingDirectory $backendDir -WindowStyle Hidden `
        -RedirectStandardOutput $outLog -RedirectStandardError $errLog

    Write-Host '[2/3] 等待后端就绪（最多 60 秒）'
    $seconds = 0
    while ($seconds -lt 60 -and -not (Test-Backend)) {
        Start-Sleep -Seconds 1
        $seconds++
    }
    if (-not (Test-Backend)) {
        throw "后端 60 秒内没起来，看 backend\run.log 与 backend\run.log.err"
    }
    Write-Host "    就绪，用时 $seconds 秒"
}

Write-Host '[3/3] 启动桌面端 ...'
Get-Process electron -ErrorAction SilentlyContinue | Stop-Process -Force
Start-Sleep -Seconds 1
Start-Process -FilePath $electron -ArgumentList '.', '--open-settings' -WorkingDirectory $desktopDir
Start-Sleep -Seconds 2

Write-Host '完成：托盘图标出现后，按 Ctrl+1 框选；右键托盘可打开设置。'
