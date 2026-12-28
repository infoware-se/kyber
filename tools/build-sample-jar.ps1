<#
.SYNOPSIS
  Build the local JAR design-default fixture from source.

.DESCRIPTION
  Compiles tools/samples/Hello.java into tools/samples/Default-Jar.jar.
  The JAR stays on disk and is not committed. The starter that ships in the
  product is extension/src/main/resources/defaults/jar.dxl.
#>
$ErrorActionPreference = "Stop"
$RepoRoot = Split-Path $PSScriptRoot -Parent
$SampleDir = Join-Path $PSScriptRoot "samples"
$Source = Join-Path $SampleDir "Hello.java"
$JarOut = Join-Path $SampleDir "Default-Jar.jar"

function Resolve-Javac {
  if ($env:JAVA_HOME) {
    $win = Join-Path $env:JAVA_HOME "bin\javac.exe"
    $unix = Join-Path $env:JAVA_HOME "bin/javac"
    if (Test-Path $win) { return $win }
    if (Test-Path $unix) { return $unix }
  }
  $cmd = Get-Command javac -ErrorAction SilentlyContinue
  if ($cmd) { return $cmd.Source }
  throw "javac not found. Set JAVA_HOME to JDK 21."
}

function Resolve-JarTool([string]$Javac) {
  $dir = Split-Path $Javac
  $win = Join-Path $dir "jar.exe"
  $unix = Join-Path $dir "jar"
  if (Test-Path $win) { return $win }
  if (Test-Path $unix) { return $unix }
  throw "jar not found next to javac"
}

if (-not (Test-Path $Source)) {
  throw "Missing $Source"
}

$javac = Resolve-Javac
$jar = Resolve-JarTool $javac
$work = Join-Path $env:TEMP "kyber-sample-jar"
if (Test-Path $work) {
  Remove-Item $work -Recurse -Force
}
New-Item -ItemType Directory -Path $work | Out-Null

& $javac -Xlint:-options --release 8 -d $work $Source
if ($LASTEXITCODE -ne 0) {
  throw "javac could not compile $Source"
}

if (Test-Path $JarOut) {
  Remove-Item $JarOut -Force
}
Push-Location $work
try {
  & $jar cf $JarOut "se/infoware/keep/Hello.class"
  if ($LASTEXITCODE -ne 0) {
    throw "jar could not write $JarOut"
  }
} finally {
  Pop-Location
}

Write-Host "Wrote $JarOut"
