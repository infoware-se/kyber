<#
.SYNOPSIS
  Run SpotBugs with Find Security Bugs on Kyber classes.

.DESCRIPTION
  Pins spotbugs-maven-plugin 4.10.5.0 and findsecbugs-plugin 1.14.0.
  Default: compile against the real keep-* jars from DRAPI_HOME.
  -Hosted: compile against KEEP stubs in pom-hosted-unit.xml so GitHub-hosted
  CI can run the same security fail-list without proprietary jars.
  Fails when a remaining security finding is in the fail list below.

.PARAMETER SkipCompile
  Reuse classes already compiled under extension/target/classes, or
  extension/target-hosted/classes with -Hosted.

.PARAMETER Hosted
  Use the hosted KEEP-stub compile. Does not need DRAPI_HOME.
#>
param(
  [switch]$SkipCompile,
  [switch]$Hosted
)

$ErrorActionPreference = "Stop"
$RepoRoot = Split-Path $PSScriptRoot -Parent
$ExtensionRoot = Join-Path $RepoRoot "extension"
$ToolsMaven = Join-Path $RepoRoot ".tools\apache-maven-3.9.9\bin\mvn.cmd"
$Exclude = Join-Path $PSScriptRoot "spotbugs-exclude.xml"
$HostedPom = Join-Path $ExtensionRoot "pom-hosted-unit.xml"
$Plugin = "com.github.spotbugs:spotbugs-maven-plugin:4.10.5.0"
$FindSecBugs = "com.h3xstream.findsecbugs:findsecbugs-plugin:1.14.0"
$FailTypes = @(
  "XXE_DOCUMENT",
  "XXE_DTD_TRANSFORM_FACTORY",
  "XXE_XSLT_TRANSFORM_FACTORY",
  "XXE_XMLSTREAMREADER",
  "POTENTIAL_XML_INJECTION",
  "PATH_TRAVERSAL_IN",
  "PATH_TRAVERSAL_OUT",
  "COMMAND_INJECTION",
  "SQL_INJECTION",
  "SQL_INJECTION_JDBC",
  "LDAP_INJECTION",
  "XPATH_INJECTION",
  "SCRIPT_ENGINE_INJECTION",
  "OBJECT_DESERIALIZATION",
  "CRLF_INJECTION_LOGS",
  "REDOS"
)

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

if ($Hosted) {
  if (-not (Test-Path $HostedPom)) {
    throw "Missing $HostedPom"
  }
  & (Join-Path $PSScriptRoot "sync-hosted-pom.ps1")
  if ($LASTEXITCODE -ne 0) { throw "sync-hosted-pom.ps1 failed" }
} elseif (-not $env:DRAPI_HOME -or -not (Test-Path $env:DRAPI_HOME)) {
  throw "Set DRAPI_HOME to a Domino REST install (keep-* JARs), or pass -Hosted. Example: `$env:DRAPI_HOME = 'C:\Domino\restapi'"
}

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
Push-Location $ExtensionRoot
try {
  if (-not $SkipCompile) {
    if ($Hosted) {
      Write-Host "=== Compile hosted KEEP-stub build ===" -ForegroundColor Cyan
      & $mvn -q -f $HostedPom -DskipTests clean compile
    } else {
      Write-Host "=== Compile full KEEP build ===" -ForegroundColor Cyan
      & $mvn -q -DskipTests clean compile
    }
    if ($LASTEXITCODE -ne 0) {
      throw "mvn compile failed (exit $LASTEXITCODE)"
    }
  }

  & $mvn -q dependency:get "-Dartifact=$FindSecBugs"
  if ($LASTEXITCODE -ne 0) {
    throw "Could not download $FindSecBugs"
  }
  $userHome = $env:USERPROFILE
  if (-not $userHome) { $userHome = $env:HOME }
  if (-not $userHome) { $userHome = $HOME }
  if (-not $userHome) {
    throw "Cannot resolve the user home directory for the Maven repository."
  }
  $pluginJar = [System.IO.Path]::Combine($userHome, ".m2", "repository", "com", "h3xstream", "findsecbugs", "findsecbugs-plugin", "1.14.0", "findsecbugs-plugin-1.14.0.jar")
  if (-not (Test-Path $pluginJar)) {
    throw "Missing $pluginJar"
  }

  Write-Host "=== SpotBugs + Find Security Bugs ===" -ForegroundColor Cyan
  $pluginArg = "-Dspotbugs.pluginList=$pluginJar"
  $excludeArg = "-Dspotbugs.excludeFilterFile=$Exclude"
  $spotbugsArgs = @(
    "-q",
    $pluginArg,
    $excludeArg,
    "$Plugin`:spotbugs",
    "-Dspotbugs.effort=Max",
    "-Dspotbugs.threshold=Low",
    "-Dspotbugs.xmlOutput=true"
  )
  if ($Hosted) {
    $spotbugsArgs = @("-f", $HostedPom) + $spotbugsArgs
  }
  & $mvn @spotbugsArgs
  if ($LASTEXITCODE -ne 0) {
    throw "SpotBugs failed (exit $LASTEXITCODE)"
  }
} finally {
  Pop-Location
}

$targetDir = if ($Hosted) { "target-hosted" } else { "target" }
$xmlPath = Join-Path $ExtensionRoot "$targetDir\spotbugsXml.xml"
if (-not (Test-Path $xmlPath)) {
  throw "Missing $xmlPath"
}

[xml]$report = Get-Content $xmlPath
$bugs = @($report.BugCollection.BugInstance)
$failing = @($bugs | Where-Object { $FailTypes -contains $_.type })
Write-Host ("SpotBugs findings: {0}; security fail-list: {1}" -f $bugs.Count, $failing.Count)
if ($failing.Count -gt 0) {
  $failing | ForEach-Object {
    $src = $_.SourceLine
    if ($src -is [array]) { $src = $src[0] }
    Write-Host ("{0} {1}:{2}" -f $_.type, $src.sourcepath, $src.start)
  }
  throw "SpotBugs security findings remain. See extension/$targetDir/spotbugsXml.xml"
}

Write-Host "SpotBugs OK" -ForegroundColor Green
