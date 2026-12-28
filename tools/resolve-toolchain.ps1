# Shared JDK 21 and Maven lookup for tools/*.ps1.
# Dot-source this file. Callers set $RepoRoot first. Resolve-Mvn also reads $ToolsMaven.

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
