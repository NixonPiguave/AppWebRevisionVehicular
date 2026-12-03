param([string]$JavaHome = $env:JAVA_HOME)
$ErrorActionPreference = 'Stop'
$backendRoot = Split-Path $PSScriptRoot -Parent
if (-not $JavaHome) {
    $candidate = Join-Path $env:USERPROFILE 'Java/jdk-21'
    if (Test-Path (Join-Path $candidate 'bin/javac.exe')) { $JavaHome = $candidate }
}
if (-not $JavaHome -or -not (Test-Path (Join-Path $JavaHome 'bin/javac.exe'))) {
    throw 'Indique un JDK 21 con -JavaHome o JAVA_HOME.'
}
$previousJava = $env:JAVA_HOME
$previousPath = $env:PATH
$previousUrl = $env:SIEM_TEST_DB_URL
$previousUser = $env:SIEM_TEST_DB_USER
$previousPassword = $env:SIEM_TEST_DB_PASSWORD
Push-Location $backendRoot
try {
    $env:JAVA_HOME = $JavaHome
    $env:PATH = (Join-Path $JavaHome 'bin') + ';' + $env:PATH
    # Las credenciales se leen en memoria; no se imprimen ni se pasan en argumentos de procesos.
    $props = ConvertFrom-StringData (Get-Content 'src/main/resources/application.properties' -Raw)
    if (-not $env:SIEM_TEST_DB_URL) { $env:SIEM_TEST_DB_URL = $props['spring.datasource.url'] }
    if (-not $env:SIEM_TEST_DB_USER) { $env:SIEM_TEST_DB_USER = $props['spring.datasource.username'] }
    if (-not $env:SIEM_TEST_DB_PASSWORD) { $env:SIEM_TEST_DB_PASSWORD = $props['spring.datasource.password'] }
    Write-Host 'Probando SIEM en un esquema temporal aislado de PostgreSQL.'
    & ./mvnw.cmd '-Dtest=SiemIntegrationTest' test
    if ($LASTEXITCODE -ne 0) { throw 'Fallaron las pruebas de integración del SIEM.' }
} finally {
    $env:JAVA_HOME = $previousJava
    $env:PATH = $previousPath
    $env:SIEM_TEST_DB_URL = $previousUrl
    $env:SIEM_TEST_DB_USER = $previousUser
    $env:SIEM_TEST_DB_PASSWORD = $previousPassword
    Pop-Location
}
