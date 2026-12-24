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

function Resolve-JavaHome {
  if ($env:JAVA_HOME -and (Test-Path (Join-Path $env:JAVA_HOME "bin\java.exe"))) {
    return $env:JAVA_HOME
  }
  if ($env:JAVA_HOME -and (Test-Path (Join-Path $env:JAVA_HOME "bin/java"))) {
    return $env:JAVA_HOME
  }
  $candidates = Get-ChildItem "C:\Program Files\Microsoft\jdk-*" -Directory -ErrorAction SilentlyContinue |
    Sort-Object Name -Descending
  foreach ($dir in $candidates) {
    if (Test-Path (Join-Path $dir.FullName "bin\java.exe")) {
      return $dir.FullName
    }
  }
  return $null
}

function Resolve-Mvn {
  if (Get-Command mvn -ErrorAction SilentlyContinue) {
    return "mvn"
  }
  if (Test-Path $ToolsMaven) {
    return $ToolsMaven
  }
  $parent = Split-Path $RepoRoot -Parent
  foreach ($sib in @("drapi-iws-deploy", "domino-deploy", "domino-design")) {
    $siblingMaven = Join-Path $parent "$sib\.tools\apache-maven-3.9.9\bin\mvn.cmd"
    if (Test-Path $siblingMaven) {
      return $siblingMaven
    }
  }
  return $null
}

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
