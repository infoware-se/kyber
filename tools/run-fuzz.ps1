<#
.SYNOPSIS
  Coverage-guided Jazzer run against DxlXml parse and serialize.

.DESCRIPTION
  Compiles DxlXml and the Jazzer target under extension/src/fuzz. Needs Maven
  Central for Jazzer. Does not need DRAPI_HOME. Scorecard detects the Jazzer
  import in src/fuzz; src/test is ignored by that check.

.PARAMETER Seconds
  libFuzzer max_total_time. Default 30.
#>
param(
  [int]$Seconds = 30
)

$ErrorActionPreference = "Stop"
$RepoRoot = Split-Path $PSScriptRoot -Parent
$ExtensionRoot = Join-Path $RepoRoot "extension"
$Pom = Join-Path $ExtensionRoot "pom-fuzz.xml"
$OutDir = Join-Path $ExtensionRoot "target-fuzz"
$ClassDir = Join-Path $OutDir "classes"
$ClasspathFile = Join-Path $OutDir "jazzer.cp"
$SeedCorpusDir = Join-Path $ExtensionRoot "src\fuzz\resources\dxl-corpus"
$CorpusDir = Join-Path $OutDir "corpus"
$DxlXml = Join-Path $ExtensionRoot "src\main\java\se\infoware\domino\kyber\dbrequests\design\DxlXml.java"
$Fuzzer = Join-Path $ExtensionRoot "src\fuzz\java\se\infoware\domino\kyber\dbrequests\design\DxlXmlFuzzer.java"
$ToolsMaven = Join-Path $RepoRoot ".tools\apache-maven-3.9.9\bin\mvn.cmd"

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

function Resolve-JavaBin([string]$JavaHome, [string]$Name) {
  if ($JavaHome) {
    $win = Join-Path $JavaHome "bin\$Name.exe"
    $unix = Join-Path $JavaHome "bin/$Name"
    if (Test-Path $win) { return $win }
    if (Test-Path $unix) { return $unix }
  }
  $cmd = Get-Command $Name -ErrorAction SilentlyContinue
  if ($cmd) { return $cmd.Source }
  throw "$Name not found. Set JAVA_HOME to JDK 21."
}

if ($Seconds -lt 1) {
  throw "Seconds must be at least 1"
}
if (-not (Test-Path $Pom)) { throw "Missing $Pom" }
if (-not (Test-Path $DxlXml)) { throw "Missing $DxlXml" }
if (-not (Test-Path $Fuzzer)) { throw "Missing $Fuzzer" }
if (-not (Test-Path $SeedCorpusDir)) { throw "Missing $SeedCorpusDir" }

$javaHome = Resolve-JavaHome
if ($javaHome) {
  $env:JAVA_HOME = $javaHome
  Write-Host "JAVA_HOME=$env:JAVA_HOME"
}

$mvn = Resolve-Mvn
if (-not $mvn) {
  throw "Maven not found on PATH (or repo .tools)."
}
$java = Resolve-JavaBin $javaHome "java"
$javac = Resolve-JavaBin $javaHome "javac"

if (Test-Path $OutDir) {
  Remove-Item $OutDir -Recurse -Force
}
New-Item -ItemType Directory -Path $ClassDir | Out-Null
New-Item -ItemType Directory -Path $CorpusDir | Out-Null
Copy-Item -Path (Join-Path $SeedCorpusDir "*") -Destination $CorpusDir

Write-Host "Maven: $mvn"
& $mvn -f $Pom -q "dependency:build-classpath" "-Dmdep.outputFile=$ClasspathFile"
if ($LASTEXITCODE -ne 0) {
  throw "jazzer classpath failed (exit $LASTEXITCODE)"
}
$jazzerCp = (Get-Content -Path $ClasspathFile -Raw).Trim()
if ([string]::IsNullOrWhiteSpace($jazzerCp)) {
  throw "Empty Jazzer classpath"
}

& $javac --release 21 -cp $jazzerCp -d $ClassDir $DxlXml $Fuzzer
if ($LASTEXITCODE -ne 0) {
  throw "javac could not compile the DxlXml Jazzer target"
}

$runCp = "$ClassDir$([IO.Path]::PathSeparator)$jazzerCp"
$target = "se.infoware.domino.kyber.dbrequests.design.DxlXmlFuzzer"
Write-Host "Jazzer $target for ${Seconds}s"
Push-Location $OutDir
try {
  & $java -cp $runCp com.code_intelligence.jazzer.Jazzer `
    "--target_class=$target" `
    "--cp=$ClassDir" `
    "--instrumentation_includes=se.infoware.domino.kyber.dbrequests.design.**" `
    $CorpusDir `
    "-max_total_time=$Seconds" `
    "-print_final_stats=1"
  if ($LASTEXITCODE -ne 0) {
    throw "Jazzer failed (exit $LASTEXITCODE)"
  }
} finally {
  Pop-Location
}

Write-Host "Jazzer OK" -ForegroundColor Green
