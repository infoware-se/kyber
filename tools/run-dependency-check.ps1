<#
.SYNOPSIS
  Scan the hosted Maven graph with OWASP Dependency-Check.

.DESCRIPTION
  Pins dependency-check-maven 13.1.0 and scans extension/pom-hosted-unit.xml.
  That graph is the Central classpath Kyber CI can resolve without KEEP jars.
  The production Kyber JAR does not bundle Vert.x, Netty, or KEEP. Those jars
  come from DRAPI at runtime.

  Fails the build when a finding has a CVSS score of 7 or higher.
  Reads an NVD API key from NVD_API_KEY when that variable is set.
  Reports land under extension/target-hosted/dependency-check-report.*.

.PARAMETER SkipUpdate
  Scan against the local NVD database without downloading updates.
  Requires a previous successful update.
#>
param(
  [switch]$SkipUpdate
)

$ErrorActionPreference = "Stop"
$RepoRoot = Split-Path $PSScriptRoot -Parent
$ExtensionRoot = Join-Path $RepoRoot "extension"
$Pom = Join-Path $ExtensionRoot "pom-hosted-unit.xml"
$ToolsMaven = Join-Path $RepoRoot ".tools\apache-maven-3.9.9\bin\mvn.cmd"
$Plugin = "org.owasp:dependency-check-maven:13.1.0"
function Resolve-UserHome {
  if ($env:USERPROFILE) {
    return $env:USERPROFILE
  }
  if ($env:HOME) {
    return $env:HOME
  }
  if ($HOME) {
    return $HOME
  }
  throw "Cannot resolve the user home directory for the Maven repository."
}

$DataDir = [System.IO.Path]::Combine((Resolve-UserHome), ".m2", "repository", "org", "owasp", "dependency-check-data")
$DbFile = Get-ChildItem $DataDir -Recurse -Filter "odc.mv.db" -ErrorAction SilentlyContinue |
  Select-Object -First 1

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
if ($env:NVD_API_KEY) {
  Write-Host "NVD_API_KEY=set"
} else {
  Write-Host "NVD_API_KEY=unset"
}

$nvdArgs = @(
  "-DnvdApiKeyEnvironmentVariable=NVD_API_KEY",
  "-DnvdApiDelay=6000",
  "-DnvdMaxRetryCount=20"
)

Push-Location $ExtensionRoot
try {
  if ($SkipUpdate) {
    if (-not $DbFile) {
      throw "No local NVD database. Run without -SkipUpdate first."
    }
    Write-Host "Skipping NVD update (-SkipUpdate)"
  } else {
    Write-Host "=== Update NVD database ===" -ForegroundColor Cyan
    $updated = $false
    for ($attempt = 1; $attempt -le 5; $attempt++) {
      & $mvn -f $Pom @nvdArgs "$Plugin`:update-only"
      if ($LASTEXITCODE -eq 0) {
        $updated = $true
        break
      }
      if ($attempt -ge 5) {
        throw "dependency-check NVD update failed (exit $LASTEXITCODE)"
      }
      $delay = 15 * $attempt
      Write-Host "NVD update failed (attempt $attempt). Retrying in ${delay}s"
      Start-Sleep -Seconds $delay
    }
    if (-not $updated) {
      throw "dependency-check NVD update failed"
    }
  }

  Write-Host "=== Scan hosted Maven dependencies ===" -ForegroundColor Cyan
  & $mvn -f $Pom @nvdArgs "-DautoUpdate=false" "-DfailBuildOnCVSS=7" "-Dformat=ALL" "$Plugin`:check"
  if ($LASTEXITCODE -ne 0) {
    throw "dependency-check scan failed (exit $LASTEXITCODE)"
  }
  Write-Host "Dependency-Check OK" -ForegroundColor Green
} finally {
  Pop-Location
}
