<#
.SYNOPSIS
  Publish a Kyber GitHub Release with all assets attached before publication.

.DESCRIPTION
  GitHub immutable releases lock the tag and assets after publish. This script
  creates a draft, uploads the gate JAR, SHA-256 file, and CycloneDX SBOM, then
  publishes. GitHub artifact attestation then signs the published JAR.

.PARAMETER Version
  Release version without the v prefix, for example 0.26.43.

.PARAMETER NotesFile
  Markdown file whose text becomes the release notes. Must include the JAR SHA-256.
#>
param(
  [Parameter(Mandatory = $true)]
  [string]$Version,
  [Parameter(Mandatory = $true)]
  [string]$NotesFile
)

$ErrorActionPreference = "Stop"
$RepoRoot = Split-Path $PSScriptRoot -Parent
Set-Location $RepoRoot

$tag = "v$Version"
$jar = Join-Path $RepoRoot "infoware-kyber-$Version.jar"
$sha = Join-Path $RepoRoot "infoware-kyber-$Version.jar.sha256"
$sbom = Join-Path $RepoRoot "infoware-kyber-$Version.cdx.json"

foreach ($path in @($jar, $sha, $sbom, $NotesFile)) {
  if (-not (Test-Path $path)) {
    throw "Missing $path"
  }
}

$hash = (Get-Content -Path $sha -Raw).Trim().Split(" ", 2)[0]
$notes = Get-Content -Path $NotesFile -Raw
if ($notes -notmatch [regex]::Escape($hash)) {
  throw "Release notes must include the JAR SHA-256 $hash"
}

$existing = gh release view $tag --json isDraft,tagName 2>$null
if ($LASTEXITCODE -eq 0 -and $existing) {
  $info = $existing | ConvertFrom-Json
  if (-not $info.isDraft) {
    throw "Release $tag is already published"
  }
} else {
  gh release create $tag --draft --title "Kyber $Version" --notes-file $NotesFile
  if ($LASTEXITCODE -ne 0) {
    throw "gh release create --draft failed"
  }
}

gh release upload $tag $jar $sha $sbom --clobber
if ($LASTEXITCODE -ne 0) {
  throw "gh release upload failed"
}

gh release edit $tag --draft=false
if ($LASTEXITCODE -ne 0) {
  throw "gh release edit --draft=false failed"
}

Write-Host "Published $tag. GitHub artifact attestation signs the JAR next."
