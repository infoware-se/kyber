<#
.SYNOPSIS
  Run the Domino-free unit suite on hosted CI (no KEEP JARs / DRAPI_HOME).

.DESCRIPTION
  Uses extension/pom-hosted-unit.xml: JUnit, JNX API, and Vert.x from Maven Central,
  plus compile-time KEEP stubs. JaCoCo fails when hosted line coverage is below 30%.
  Full suite with real KEEP jars remains tools/run-unit-tests.ps1.
#>
param(
  [string]$Test = ""
)

$ErrorActionPreference = "Stop"
$RepoRoot = Split-Path $PSScriptRoot -Parent
$ExtensionRoot = Join-Path $RepoRoot "extension"
$Pom = Join-Path $ExtensionRoot "pom-hosted-unit.xml"
$ToolsMaven = Join-Path $RepoRoot ".tools\apache-maven-3.9.9\bin\mvn.cmd"
. (Join-Path $PSScriptRoot "resolve-toolchain.ps1")

if (-not (Test-Path $Pom)) {
  throw "Missing $Pom"
}

& (Join-Path $PSScriptRoot "sync-hosted-pom.ps1")
if ($LASTEXITCODE -ne 0) { throw "sync-hosted-pom.ps1 failed" }

$javaHome = Resolve-JavaHome
if ($javaHome) {
  $env:JAVA_HOME = $javaHome
  Write-Host "JAVA_HOME=$env:JAVA_HOME"
}

$mvn = Resolve-Mvn
if (-not $mvn) {
  throw "Maven not found on PATH (or repo .tools)."
}

Write-Host "Maven: $mvn"
Write-Host "POM: $Pom"
Push-Location $ExtensionRoot
try {
  if ($Test) {
    & $mvn -f $Pom -q clean "-Dtest=$Test" test
  } else {
    & $mvn -f $Pom -q clean test
  }
  if ($LASTEXITCODE -ne 0) {
    throw "hosted-unit mvn test failed (exit $LASTEXITCODE)"
  }
  Write-Host "Hosted unit tests OK" -ForegroundColor Green
} finally {
  Pop-Location
}
