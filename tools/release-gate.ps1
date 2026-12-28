<#
.SYNOPSIS
  Pre-release gate for Kyber: versions, Java format, Dependency-Check, SpotBugs, clean defaults tree, unit/package, SHA-256, SBOM, Extended smoke.

.DESCRIPTION
  Kyber product quality only (/api/kyber-v1). Does not call Aldhani (MCP) or Yavin (deploy).
  Yavin owns post-deploy "what's loaded on the host" smoke; this gate is pre-tag API quality.

.PARAMETER SkipSmoke
  Skip tools/smoke-kyber-api.ps1 -Extended (unit + package only).

.PARAMETER SkipInstall
  Do not pass -InstallToDrapi to build.ps1 (package JAR only; smoke may need a prior install).
#>
param(
  [switch]$SkipSmoke,
  [switch]$SkipInstall
)

$ErrorActionPreference = "Stop"
$RepoRoot = Split-Path $PSScriptRoot -Parent
Set-Location $RepoRoot

Write-Host "=== Kyber release-gate (not Aldhani / not Yavin) ===" -ForegroundColor Cyan

# --- clean tree for release resources ---
$porcelain = & git status --porcelain
if ($LASTEXITCODE -ne 0) { throw "git status failed" }

$dirtyTracked = @($porcelain | Where-Object { $_ -match '^(M|A|D|R|C|U|\sM|\sD)' -or ($_ -match '^..' -and $_ -notmatch '^\?\?') })
if ($dirtyTracked.Count -gt 0) {
  Write-Host ($dirtyTracked -join "`n") -ForegroundColor Red
  throw "Working tree has uncommitted changes — commit before release-gate"
}
# Untracked under defaults/ is always a hard fail (missed skeleton / starter).
$untrackedDefaults = @($porcelain | Where-Object {
  $_ -match '^\?\? extension/src/main/resources/defaults/' -or
  $_ -match '^\?\? extension\\src\\main\\resources\\defaults\\'
})
if ($untrackedDefaults.Count -gt 0) {
  Write-Host ($untrackedDefaults -join "`n") -ForegroundColor Red
  throw "Untracked files under extension/src/main/resources/defaults/ — commit or remove before release"
}

& (Join-Path $PSScriptRoot "check-version-sync.ps1")
if ($LASTEXITCODE -ne 0) { throw "check-version-sync.ps1 failed" }

& (Join-Path $PSScriptRoot "check-java-format.ps1")
if ($LASTEXITCODE -ne 0) { throw "check-java-format.ps1 failed" }

& (Join-Path $PSScriptRoot "run-dependency-check.ps1")
if ($LASTEXITCODE -ne 0) { throw "run-dependency-check.ps1 failed" }

$pomLine = Select-String -Path (Join-Path $RepoRoot "extension\pom.xml") -Pattern '<version>([^<]+)</version>' |
  Select-Object -First 1
$version = $pomLine.Matches.Groups[1].Value

if (-not $env:DRAPI_HOME -or -not (Test-Path $env:DRAPI_HOME)) {
  throw "Set DRAPI_HOME to a Domino REST install (keep-* JARs). Example: `$env:DRAPI_HOME = 'C:\Domino\restapi'"
}

Write-Host "=== Build + unit tests (mvn package) ===" -ForegroundColor Cyan
$build = Join-Path $RepoRoot "extension\build.ps1"
$buildArgs = @{}
if (-not $SkipInstall) {
  $buildArgs["InstallToDrapi"] = $true
}
# Maven may write benign Fatal Error lines to stderr; with Stop that becomes NativeCommandError.
$buildStarted = Get-Date
$prevEap = $ErrorActionPreference
$ErrorActionPreference = "Continue"
try {
  & $build @buildArgs
} finally {
  $ErrorActionPreference = $prevEap
}
if ($LASTEXITCODE -ne 0) {
  throw "extension\build.ps1 failed (exit $LASTEXITCODE)"
}

$jarSrc = Join-Path $RepoRoot "extension\target\infoware-kyber.jar"
if (-not (Test-Path $jarSrc)) {
  throw "Missing $jarSrc after build"
}
$jarItem = Get-Item $jarSrc
if ($jarItem.LastWriteTime -lt $buildStarted.AddSeconds(-2)) {
  throw "Release JAR is older than this build: $jarSrc"
}

$porcelainAfter = & git status --porcelain
if ($LASTEXITCODE -ne 0) { throw "git status failed after build" }
$dirtyAfter = @($porcelainAfter | Where-Object { $_ -match '^(M|A|D|R|C|U|\sM|\sD)' -or ($_ -match '^..' -and $_ -notmatch '^\?\?') })
if ($dirtyAfter.Count -gt 0) {
  Write-Host ($dirtyAfter -join "`n") -ForegroundColor Red
  throw "Working tree changed during release-gate build"
}

& (Join-Path $PSScriptRoot "run-spotbugs.ps1") -SkipCompile
if ($LASTEXITCODE -ne 0) { throw "run-spotbugs.ps1 failed" }
$jarOut = Join-Path $RepoRoot "infoware-kyber-$version.jar"
Copy-Item $jarSrc $jarOut -Force
Write-Host "Release JAR: $jarOut" -ForegroundColor Green
& (Join-Path $PSScriptRoot "write-release-artifacts.ps1") -Version $version -JarPath $jarOut
if ($LASTEXITCODE -ne 0) { throw "write-release-artifacts.ps1 failed" }

if (-not $SkipSmoke) {
  Write-Host "=== Extended API smoke (Kyber only) ===" -ForegroundColor Cyan
  # Lab DRAPI often uses a private CA / self-signed cert — same as manual smoke.
  & (Join-Path $PSScriptRoot "smoke-kyber-api.ps1") -Extended -SkipCertificateCheck
  if ($LASTEXITCODE -ne 0) { throw "smoke-kyber-api.ps1 -Extended failed" }
} else {
  Write-Host "Skipped Extended smoke (-SkipSmoke)" -ForegroundColor Yellow
}

Write-Host ""
if ($SkipSmoke) {
  Write-Host "RELEASE GATE BUILD-ONLY — Kyber $version (smoke skipped)" -ForegroundColor Yellow
} else {
  Write-Host "RELEASE GATE PASSED — Kyber $version" -ForegroundColor Green
}
Write-Host "  JAR:  $jarOut"
Write-Host "  SHA:  infoware-kyber-$version.jar.sha256"
Write-Host "  SBOM: infoware-kyber-$version.cdx.json"
Write-Host "  Next: git tag v$version && .\tools\publish-release.ps1 -Version $version -NotesFile <notes.md>"
Write-Host "  Put the SHA-256 from the .sha256 file in the release note."
Write-Host "  The publish script drafts the release, attaches the JAR, SHA-256, and SBOM, then publishes."
Write-Host "  Deploy of that release onto hosts is Yavin's job, not this gate."
exit 0
