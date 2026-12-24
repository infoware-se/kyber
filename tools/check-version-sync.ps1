<#
.SYNOPSIS
  Assert Kyber version tables match extension/pom.xml.

.DESCRIPTION
  Checks README.md, extension/README.md, and OpenAPI info.version against the
  first <version> in extension/pom.xml. Also checks that shared versions in
  pom-hosted-unit.xml match pom.xml. Run tools/sync-hosted-pom.ps1 to copy those
  versions. Used by CI verify and tools/release-gate.ps1.
  Kyber-only — does not call Aldhani or Yavin.
#>
$ErrorActionPreference = "Stop"
$RepoRoot = Split-Path $PSScriptRoot -Parent
$PomPath = Join-Path $RepoRoot "extension\pom.xml"

$pomLine = Select-String -Path $PomPath -Pattern '<version>([^<]+)</version>' |
  Select-Object -First 1
if (-not $pomLine) {
  throw "No <version> found in extension/pom.xml"
}
$pom = $pomLine.Matches.Groups[1].Value
if ([string]::IsNullOrWhiteSpace($pom)) {
  throw "Empty version in extension/pom.xml"
}

Write-Host "pom=$pom"

$readme = Join-Path $RepoRoot "README.md"
$extReadme = Join-Path $RepoRoot "extension\README.md"
$openapi = Join-Path $RepoRoot "extension\src\main\resources\openapi\openapi.kyber.json"

$needle = "**Version** | $pom"
if (-not (Select-String -Path $readme -SimpleMatch -Pattern $needle)) {
  throw "README.md missing version table entry: $needle"
}
if (-not (Select-String -Path $extReadme -SimpleMatch -Pattern $needle)) {
  throw "extension/README.md missing version table entry: $needle"
}

if (-not (Select-String -Path $openapi -Pattern "`"version`"\s*:\s*`"$([regex]::Escape($pom))`"")) {
  throw "openapi.kyber.json info.version is not $pom"
}

$hostedPom = Join-Path $RepoRoot "extension\pom-hosted-unit.xml"
if (Test-Path $hostedPom) {
  $hostedVer = Select-String -Path $hostedPom -Pattern '<version>([^<]+)</version>' | Select-Object -First 1
  if (-not $hostedVer -or $hostedVer.Matches.Groups[1].Value -ne $pom) {
    throw "extension/pom-hosted-unit.xml version must match extension/pom.xml ($pom)"
  }
  foreach ($prop in @(
      "java.version",
      "keep.version",
      "domino.jnx.version",
      "maven.compiler.plugin.version",
      "maven.surefire.plugin.version",
      "junit.version",
      "jacoco.version"
    )) {
    $prod = Select-String -Path $PomPath -Pattern "<$prop>([^<]+)</$prop>" | Select-Object -First 1
    $hosted = Select-String -Path $hostedPom -Pattern "<$prop>([^<]+)</$prop>" | Select-Object -First 1
    if (-not $prod -or -not $hosted) {
      throw "Missing <$prop> in extension/pom.xml or extension/pom-hosted-unit.xml"
    }
    if ($prod.Matches.Groups[1].Value -ne $hosted.Matches.Groups[1].Value) {
      throw "extension/pom-hosted-unit.xml <$prop> must match extension/pom.xml ($($prod.Matches.Groups[1].Value))"
    }
  }
}

$commentTest = Join-Path $RepoRoot "extension\src\test\java\se\infoware\domino\kyber\dbrequests\design\DesignCommentTest.java"
if (-not (Select-String -Path $commentTest -SimpleMatch -Pattern "assertEquals(`"$pom`", DesignComment.version())")) {
  throw "DesignCommentTest packagedVersionIsTheCurrentRelease must expect $pom"
}
if (-not (Select-String -Path $commentTest -SimpleMatch -Pattern "Kyber $pom Infoware - The Comment")) {
  throw "DesignCommentTest must stamp Kyber $pom Infoware - The Comment"
}

$kyberProps = Join-Path $RepoRoot "extension\src\main\resources\kyber.properties"
if (-not (Select-String -Path $kyberProps -SimpleMatch -Pattern 'kyber.version=${project.version}')) {
  throw "kyber.properties must filter kyber.version from project.version"
}

foreach ($name in @("LICENSE", "SECURITY.md")) {
  $p = Join-Path $RepoRoot $name
  if (-not (Test-Path $p)) {
    throw "Missing $name"
  }
}

Write-Host "Version sync OK ($pom)" -ForegroundColor Green
exit 0
