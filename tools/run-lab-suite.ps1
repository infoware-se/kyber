<#
.SYNOPSIS
  Lab quality suite: version sync, Java format, Dependency-Check, full unit tests, SpotBugs, and must-pass live smoke.

.DESCRIPTION
  Needs DRAPI_HOME, a running Domino REST API, and the gitignored .env credentials.
  Pass -SkipCertificateCheck on this lab. Does not call Aldhani or Yavin.
  Does not install the JAR. Install first with extension/build.ps1 -InstallToDrapi.

.PARAMETER SkipCertificateCheck
  Pass curl -k to smoke. Leave this off for a certificate the machine trusts.

.PARAMETER SkipSmoke
  Run version sync, Java format, Dependency-Check, full unit tests, and SpotBugs only.

.PARAMETER NsfPath
  Smoke NSF. Default: kybertest.nsf.
#>
param(
  [switch]$SkipCertificateCheck,
  [switch]$SkipSmoke,
  [string]$NsfPath = ""
)

$ErrorActionPreference = "Stop"
$RepoRoot = Split-Path $PSScriptRoot -Parent
Set-Location $RepoRoot

Write-Host "=== Kyber lab suite ===" -ForegroundColor Cyan

& (Join-Path $PSScriptRoot "check-version-sync.ps1")
if ($LASTEXITCODE -ne 0) { throw "check-version-sync.ps1 failed" }

& (Join-Path $PSScriptRoot "check-java-format.ps1")
if ($LASTEXITCODE -ne 0) { throw "check-java-format.ps1 failed" }

& (Join-Path $PSScriptRoot "run-dependency-check.ps1")
if ($LASTEXITCODE -ne 0) { throw "run-dependency-check.ps1 failed" }

if (-not $env:DRAPI_HOME -or -not (Test-Path $env:DRAPI_HOME)) {
  throw "Set DRAPI_HOME to a Domino REST install (keep-* JARs). Example: `$env:DRAPI_HOME = 'C:\Domino\restapi'"
}

Write-Host "=== Full unit tests ===" -ForegroundColor Cyan
& (Join-Path $PSScriptRoot "run-unit-tests.ps1")
if ($LASTEXITCODE -ne 0) { throw "run-unit-tests.ps1 failed" }

Write-Host "=== SpotBugs ===" -ForegroundColor Cyan
& (Join-Path $PSScriptRoot "run-spotbugs.ps1")
if ($LASTEXITCODE -ne 0) { throw "run-spotbugs.ps1 failed" }

if ($SkipSmoke) {
  Write-Host "Skipped must-pass smoke (-SkipSmoke)" -ForegroundColor Yellow
} else {
  Write-Host "=== Must-pass smoke ===" -ForegroundColor Cyan
  $smokeArgs = @{}
  if ($SkipCertificateCheck) { $smokeArgs["SkipCertificateCheck"] = $true }
  if ($NsfPath) { $smokeArgs["NsfPath"] = $NsfPath }
  & (Join-Path $PSScriptRoot "smoke-kyber-api.ps1") @smokeArgs
  if ($LASTEXITCODE -ne 0) { throw "smoke-kyber-api.ps1 failed" }
}

Write-Host "LAB SUITE PASSED" -ForegroundColor Green
exit 0
