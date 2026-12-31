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

# gh writes "release not found" to stderr. Windows PowerShell treats that native
# stderr as a terminating error while ErrorActionPreference is Stop.
function Invoke-Gh {
  param(
    [Parameter(Mandatory = $true)]
    [string[]]$GhArgs
  )
  $prev = $ErrorActionPreference
  $ErrorActionPreference = "Continue"
  try {
    $output = & gh @GhArgs 2>$null
    return @{
      ExitCode = $LASTEXITCODE
      Output = $output
    }
  } finally {
    $ErrorActionPreference = $prev
  }
}

$view = Invoke-Gh -GhArgs @("release", "view", $tag, "--json", "isDraft,tagName")
if ($view.ExitCode -eq 0 -and $view.Output) {
  $info = $view.Output | ConvertFrom-Json
  if (-not $info.isDraft) {
    throw "Release $tag is already published"
  }
} else {
  $created = Invoke-Gh -GhArgs @(
    "release", "create", $tag, "--draft", "--title", "Kyber $Version", "--notes-file", $NotesFile
  )
  if ($created.ExitCode -ne 0) {
    throw "gh release create --draft failed"
  }
}

$uploaded = Invoke-Gh -GhArgs @("release", "upload", $tag, $jar, $sha, $sbom, "--clobber")
if ($uploaded.ExitCode -ne 0) {
  throw "gh release upload failed"
}

$published = Invoke-Gh -GhArgs @("release", "edit", $tag, "--draft=false")
if ($published.ExitCode -ne 0) {
  throw "gh release edit --draft=false failed"
}

Write-Host "Published $tag. GitHub artifact attestation signs the JAR next."
