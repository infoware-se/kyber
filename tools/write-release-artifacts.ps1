<#
.SYNOPSIS
  Write the release JAR SHA-256 and CycloneDX SBOM next to the gate JAR.

.DESCRIPTION
  Needs the packaged JAR at extension/target/infoware-kyber.jar and DRAPI_HOME
  so the production POM can resolve KEEP. Writes:
    infoware-kyber-<version>.jar.sha256
    infoware-kyber-<version>.cdx.json
  Does not sign. GitHub artifact attestation signs the published JAR.
#>
param(
  [Parameter(Mandatory = $true)]
  [string]$Version,
  [Parameter(Mandatory = $true)]
  [string]$JarPath
)

$ErrorActionPreference = "Stop"
$RepoRoot = Split-Path $PSScriptRoot -Parent
$ExtensionRoot = Join-Path $RepoRoot "extension"
$ToolsMaven = Join-Path $RepoRoot ".tools\apache-maven-3.9.9\bin\mvn.cmd"
. (Join-Path $PSScriptRoot "resolve-toolchain.ps1")

if (-not (Test-Path $JarPath)) {
  throw "Missing release JAR $JarPath"
}

$hash = (Get-FileHash -Algorithm SHA256 -Path $JarPath).Hash.ToLowerInvariant()
$shaPath = Join-Path $RepoRoot "infoware-kyber-$Version.jar.sha256"
Set-Content -Path $shaPath -Value "$hash  infoware-kyber-$Version.jar" -Encoding ascii -NoNewline
Add-Content -Path $shaPath -Value "" -Encoding ascii
Write-Host "SHA-256: $hash"

$mvn = Resolve-Mvn
if (-not $mvn) {
  throw "Maven not found on PATH (or repo .tools)."
}

Push-Location $ExtensionRoot
try {
  & $mvn -q org.cyclonedx:cyclonedx-maven-plugin:2.9.3:makeAggregateBom "-DoutputFormat=json" "-DoutputName=bom"
  if ($LASTEXITCODE -ne 0) {
    throw "CycloneDX SBOM failed (exit $LASTEXITCODE)"
  }
} finally {
  Pop-Location
}

$bomSrc = Join-Path $ExtensionRoot "target\bom.json"
if (-not (Test-Path $bomSrc)) {
  throw "Missing $bomSrc after CycloneDX"
}
$bomOut = Join-Path $RepoRoot "infoware-kyber-$Version.cdx.json"
Copy-Item $bomSrc $bomOut -Force
Write-Host "SBOM: $bomOut"
Write-Host "SHA file: $shaPath"
