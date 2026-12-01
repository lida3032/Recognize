$ErrorActionPreference = 'Stop'

# 固定 JDK 17 与 UTF-8，不动系统 JAVA_HOME
$jdk = 'C:\Users\27276\AppData\Local\Programs\Microsoft\jdk-17.0.10.7-hotspot'
if (-not (Test-Path "$jdk\bin\java.exe")) {
    Write-Error "找不到 JDK 17：$jdk"
}

$env:JAVA_HOME = $jdk
$env:MAVEN_OPTS = '-Dfile.encoding=UTF-8'

$pom = Join-Path $PSScriptRoot '..\backend\pom.xml'
Write-Output "JAVA_HOME=$env:JAVA_HOME"
Write-Output "POM=$pom"
mvn -f $pom spring-boot:run
