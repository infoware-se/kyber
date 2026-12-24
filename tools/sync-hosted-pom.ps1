<#
.SYNOPSIS
  Copy shared Maven versions from extension/pom.xml into pom-hosted-unit.xml.

.DESCRIPTION
  Dependabot updates extension/pom.xml only. Hosted CI uses pom-hosted-unit.xml.
  This script copies the shared properties so the two POMs stay aligned.
  Pass -Check to fail when the hosted POM is stale instead of rewriting it.
#>
param(
  [switch]$Check
)

$ErrorActionPreference = "Stop"
$RepoRoot = Split-Path $PSScriptRoot -Parent
$PomPath = Join-Path $RepoRoot "extension\pom.xml"
$HostedPom = Join-Path $RepoRoot "extension\pom-hosted-unit.xml"
$Props = @(
  "java.version",
  "keep.version",
  "domino.jnx.version",
  "maven.compiler.plugin.version",
  "maven.surefire.plugin.version",
  "junit.version",
  "jacoco.version"
)

if (-not (Test-Path $PomPath)) { throw "Missing $PomPath" }
if (-not (Test-Path $HostedPom)) { throw "Missing $HostedPom" }

$pomText = Get-Content -Path $PomPath -Raw
$hostedText = Get-Content -Path $HostedPom -Raw
$changed = $false

$pomVer = [regex]::Match($pomText, '<version>([^<]+)</version>')
if (-not $pomVer.Success) { throw "No <version> found in extension/pom.xml" }
$hostedVer = [regex]::Match($hostedText, '<version>([^<]+)</version>')
if (-not $hostedVer.Success) { throw "No <version> found in extension/pom-hosted-unit.xml" }
if ($hostedVer.Groups[1].Value -ne $pomVer.Groups[1].Value) {
  if ($Check) {
    throw "extension/pom-hosted-unit.xml version must match extension/pom.xml ($($pomVer.Groups[1].Value))"
  }
  $hostedText = [regex]::Replace($hostedText, '<version>[^<]+</version>', "<version>$($pomVer.Groups[1].Value)</version>", 1)
  $changed = $true
}

foreach ($prop in $Props) {
  $prod = [regex]::Match($pomText, "<$prop>([^<]+)</$prop>")
  $hosted = [regex]::Match($hostedText, "<$prop>([^<]+)</$prop>")
  if (-not $prod.Success -or -not $hosted.Success) {
    throw "Missing <$prop> in extension/pom.xml or extension/pom-hosted-unit.xml"
  }
  if ($prod.Groups[1].Value -ne $hosted.Groups[1].Value) {
    if ($Check) {
      throw "extension/pom-hosted-unit.xml <$prop> must match extension/pom.xml ($($prod.Groups[1].Value))"
    }
    $hostedText = [regex]::Replace($hostedText, "<$prop>[^<]+</$prop>", "<$prop>$($prod.Groups[1].Value)</$prop>", 1)
    $changed = $true
  }
}

if ($Check) {
  Write-Host "Hosted POM versions match pom.xml"
  exit 0
}

if ($changed) {
  $utf8 = New-Object System.Text.UTF8Encoding $false
  [System.IO.File]::WriteAllText($HostedPom, $hostedText, $utf8)
  Write-Host "Updated extension/pom-hosted-unit.xml from extension/pom.xml"
} else {
  Write-Host "Hosted POM already matches pom.xml"
}
exit 0
