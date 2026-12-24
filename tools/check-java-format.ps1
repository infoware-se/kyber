<#
.SYNOPSIS
  Check or apply Google Java Format on Kyber Java sources.

.DESCRIPTION
  Pins google-java-format 2.0.0 (Google style: 2-space indent, 100 columns).
  Formats tracked Java under extension/src and tools/samples.
  Used by CI verify, the lab suite, and the release gate.
  Pass -Replace to rewrite files. The default is a dry-run check.

.PARAMETER Replace
  Write formatted output back to the source files.
#>
param(
  [switch]$Replace
)

$ErrorActionPreference = "Stop"
$RepoRoot = Split-Path $PSScriptRoot -Parent
$Version = "2.0.0"
$Sha256 = "c78feb48c549fa7114b7ea11db3b456808f7b371ffe84e6643a44dd2f9588639"
$JarName = "google-java-format-$Version-all-deps.jar"
$JarUrl = "https://repo.maven.apache.org/maven2/com/google/googlejavaformat/google-java-format/$Version/$JarName"
$CacheDir = Join-Path $PSScriptRoot ".cache"
$JarPath = Join-Path $CacheDir $JarName

function Resolve-Java {
  if ($env:JAVA_HOME) {
    $win = Join-Path $env:JAVA_HOME "bin\java.exe"
    $unix = Join-Path $env:JAVA_HOME "bin/java"
    if (Test-Path $win) { return $win }
    if (Test-Path $unix) { return $unix }
  }
  $cmd = Get-Command java -ErrorAction SilentlyContinue
  if ($cmd) { return $cmd.Source }
  $candidates = Get-ChildItem "C:\Program Files\Microsoft\jdk-*" -Directory -ErrorAction SilentlyContinue |
    Sort-Object Name -Descending
  foreach ($dir in $candidates) {
    $exe = Join-Path $dir.FullName "bin\java.exe"
    if (Test-Path $exe) { return $exe }
  }
  return $null
}

function Get-JavaFiles {
  $roots = @(
    (Join-Path $RepoRoot "extension\src"),
    (Join-Path $RepoRoot "tools\samples")
  )
  $files = @()
  foreach ($root in $roots) {
    if (-not (Test-Path $root)) { continue }
    $files += Get-ChildItem -Path $root -Filter "*.java" -Recurse -File |
      ForEach-Object { $_.FullName }
  }
  return $files
}

$java = Resolve-Java
if (-not $java) {
  throw "Java not found. Set JAVA_HOME to JDK 21."
}

New-Item -ItemType Directory -Force -Path $CacheDir | Out-Null
if (-not (Test-Path $JarPath)) {
  Write-Host "Downloading $JarName"
  $attempt = 0
  while ($true) {
    $attempt++
    try {
      Invoke-WebRequest -Uri $JarUrl -OutFile $JarPath
      break
    } catch {
      if (Test-Path $JarPath) {
        Remove-Item $JarPath -Force
      }
      if ($attempt -ge 5) {
        throw
      }
      $delay = 10 * $attempt
      Write-Host "Download failed (attempt $attempt): $($_.Exception.Message). Retrying in ${delay}s"
      Start-Sleep -Seconds $delay
    }
  }
}
$hash = (Get-FileHash -Algorithm SHA256 -Path $JarPath).Hash.ToLowerInvariant()
if ($hash -ne $Sha256) {
  Remove-Item $JarPath -Force
  throw "google-java-format SHA-256 mismatch: $hash"
}

$files = @(Get-JavaFiles)
if ($files.Count -lt 1) {
  throw "No Java sources found under extension/src or tools/samples"
}

$tabHits = @()
foreach ($file in $files) {
  $lineNo = 0
  foreach ($line in [IO.File]::ReadAllLines($file)) {
    $lineNo++
    if ($line -match "^\t") {
      $tabHits += "$file`:$lineNo"
      break
    }
  }
}
if ($tabHits.Count -gt 0) {
  Write-Host ($tabHits -join "`n")
  throw "Java sources must use spaces, not tabs ($($tabHits.Count) file(s))"
}

$listFile = Join-Path $CacheDir "java-files.txt"
$utf8 = New-Object System.Text.UTF8Encoding $false
[IO.File]::WriteAllLines($listFile, $files, $utf8)

$gjfArgs = @("-jar", $JarPath)
if ($Replace) {
  $gjfArgs += "--replace"
} else {
  $gjfArgs += @("--dry-run", "--set-exit-if-changed")
}
$gjfArgs += "@$listFile"

Write-Host "Google Java Format $Version ($($files.Count) files)"
& $java @gjfArgs
$code = $LASTEXITCODE
if ($Replace) {
  if ($code -ne 0) { throw "google-java-format --replace failed (exit $code)" }
  Write-Host "Java format applied" -ForegroundColor Green
  exit 0
}
if ($code -ne 0) {
  throw "Java sources are not Google Java Format $Version. Run: .\tools\check-java-format.ps1 -Replace"
}
Write-Host "Java format OK" -ForegroundColor Green
exit 0
