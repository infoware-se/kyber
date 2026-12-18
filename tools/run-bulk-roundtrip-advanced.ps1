<#
.SYNOPSIS
  Bulk DXL round-trip regress across Domino NTF copies (+ OpenNTF ext).

.PARAMETER CompareMode
  Passed to smoke-dxl-roundtrip.ps1: import (default, acceptance only),
  presence (second export + key match), or full (normalized DXL equality).

.PARAMETER Parallel
  How many NSF smokes to run at once (1 = serial). Default 3 for presence/import speed.

.PARAMETER MaxElementsPerChunk
  Passed to smoke. 0 = adaptive (recommended). Use 75 only for huge NSF debugging.

.PARAMETER AllDominoNtf
  Ensure KyberEnabled copies of every Domino .ntf and round-trip each
  (kyber_ref\rt_ntf_<name>.nsf). Default.

.PARAMETER CuratedOnly
  Previous 10-app coverage set only (faster).

.PARAMETER IncludeBrokenDominoNtf
  Also round-trip Domino/template NSFs that fail GET /export (hidden design /
  inconsistent data). Default skips them — not Kyber DXL gaps.

.PARAMETER SkipCompleted
  Skip NSF when ignore/roundtrip-bulk-<name>.json already has matching compareMode
  and is clean (importFailed=0, assertFail=0, and for presence/full missingAbsent=0).
#>
param(
  [switch]$SkipCertificateCheck,
  [int]$TimeoutSec = 1200,
  [int]$MaxElementsPerChunk = 0,
  [int]$Parallel = 3,
  [ValidateSet("import", "presence", "full")]
  [string]$CompareMode = "import",
  [switch]$AllDominoNtf,
  [switch]$CuratedOnly,
  [switch]$SkipEnsure,
  [switch]$IncludeBrokenDominoNtf,
  [switch]$SkipCompleted,
  # Passed to smoke: fail when missingDupCount > 0 (strict; off by default).
  [switch]$FailOnMissingDup,
  # Passed to smoke: do not auto-baseline missingDup against prior OutJson.
  [switch]$SkipMissingDupBaseline,
  # Passed to every smoke when set (pins one known-good JSON for a small/debug run).
  [string]$MissingDupBaselineJson = "",
  # Directory of prior smoke JSON; each NSF gets roundtrip-bulk-<name>.json when present.
  [string]$MissingDupBaselineDir = ""
)

$ErrorActionPreference = "Continue"
$RepoRoot = Split-Path $PSScriptRoot -Parent
if ($Parallel -lt 1) { $Parallel = 1 }

if (-not $CuratedOnly) { $AllDominoNtf = $true }

$curated = @(
  "rt_notebook.nsf",
  "rt_resource.nsf",
  "rt_discussion.nsf",
  "rt_nntp.nsf",
  "rt_doclibrary.nsf",
  "rt_blog.nsf",
  "ias.nsf",
  "ias_servers.nsf",
  "rt_pab.nsf",
  "rt_bookmark.nsf"
)

if ($AllDominoNtf -and -not $SkipEnsure) {
  Write-Host "Ensuring Domino NTF copies…"
  $ensureArgs = @(
    "-NoProfile", "-ExecutionPolicy", "Bypass",
    "-File", (Join-Path $PSScriptRoot "ensure-domino-ntf-copies.ps1")
  )
  & powershell @ensureArgs
}

if ($CuratedOnly) {
  $nsfs = $curated
} else {
  $mapPath = Join-Path $RepoRoot "ignore\domino-ntf-copies.json"
  if (-not (Test-Path $mapPath)) {
    throw "Missing $mapPath — run ensure-domino-ntf-copies.ps1 first"
  }
  $map = Get-Content $mapPath -Raw | ConvertFrom-Json
  $nsfs = @($map | ForEach-Object { $_.nsf })
  foreach ($extra in @("ias.nsf", "ias_servers.nsf")) {
    if ($nsfs -notcontains $extra) { $nsfs += $extra }
  }
  $extMapPath = Join-Path $RepoRoot "ignore\openntf-ext-copies.json"
  if (Test-Path $extMapPath) {
    $extMap = Get-Content $extMapPath -Raw | ConvertFrom-Json
    foreach ($row in @($extMap)) {
      $p = $row.nsfPath
      if (-not $p) { $p = $row.nsf }
      if ($p -and $nsfs -notcontains $p) { $nsfs += $p }
    }
  }
}

$brokenDominoNtf = @(
  "kyber_ref\rt_ntf_cppfbws.nsf",
  "kyber_ref\rt_ntf_events4.nsf"
)
if (-not $IncludeBrokenDominoNtf) {
  $before = $nsfs.Count
  $nsfs = @($nsfs | Where-Object {
    $n = $_ -replace '/', '\'
    $brokenDominoNtf -notcontains $n
  })
  $skippedBroken = $before - $nsfs.Count
  if ($skippedBroken -gt 0) {
    Write-Host ("Skipping {0} Domino-broken NSF(s) (use -IncludeBrokenDominoNtf to force): {1}" -f `
      $skippedBroken, ($brokenDominoNtf -join ", "))
  }
}

function Test-PriorResultClean($prior, [string]$Mode) {
  if ($null -eq $prior) { return $false }
  if ([string]$prior.compareMode -ne $Mode) { return $false }
  if ([int]$prior.importFailed -gt 0) { return $false }
  # Frameset size assert + normalized DXL identity are the full-mode clean gate.
  if ($Mode -eq "full" -and [int]$prior.assertFailCount -gt 0) { return $false }
  if ($Mode -eq "full" -and $null -ne $prior.dxlChangedCount -and [int]$prior.dxlChangedCount -gt 0) {
    return $false
  }
  if ($Mode -ne "import") {
    # Older JSON sometimes omitted missingAbsentCount; derive from arrays / missingCount.
    $absent = $prior.missingAbsentCount
    if ($null -eq $absent) {
      if ($null -ne $prior.missingAbsent) {
        $absent = @($prior.missingAbsent).Count
      } elseif ($null -ne $prior.missingCount -and [int]$prior.missingCount -eq 0) {
        $absent = 0
      } else {
        return $false
      }
    }
    if ([int]$absent -gt 0) { return $false }
  }
  return $true
}

function New-SmokeResultRow([string]$Nsf, $Code, $Row, [bool]$Skipped = $false) {
  return [pscustomobject]@{
    nsf = $Nsf
    exit = $Code
    compareMode = $CompareMode
    matched = $Row.matched
    missing = $Row.missingCount
    missingAbsent = $Row.missingAbsentCount
    missingDup = $Row.missingDupCount
    assertFail = $Row.assertFailCount
    dxlChanged = $Row.dxlChangedCount
    importFailed = $Row.importFailed
    seconds = $Row.seconds
    sourceElements = $Row.sourceElements
    skippedCompleted = $Skipped
  }
}

Write-Host ("Round-trip set: {0} NSF(s)  CompareMode={1}  Parallel={2}  MaxElementsPerChunk={3}" -f `
  $nsfs.Count, $CompareMode, $Parallel, $MaxElementsPerChunk)

$summary = @()
$skippedCompleted = 0
$queue = New-Object System.Collections.Generic.List[string]
foreach ($nsf in $nsfs) {
  $out = Join-Path $RepoRoot "ignore\roundtrip-bulk-$([IO.Path]::GetFileNameWithoutExtension($nsf)).json"
  if ($SkipCompleted -and (Test-Path $out)) {
    try {
      $prior = Get-Content $out -Raw | ConvertFrom-Json
      if (Test-PriorResultClean $prior $CompareMode) {
        Write-Host ("SkipCompleted: {0} (missingAbsent={1} importFailed={2})" -f `
          $nsf, $prior.missingAbsentCount, $prior.importFailed)
        $summary += New-SmokeResultRow $nsf 0 $prior $true
        $skippedCompleted++
        continue
      }
    } catch {
      Write-Host "SkipCompleted: could not read $out — re-running"
    }
  }
  [void]$queue.Add($nsf)
}

$smokeScript = Join-Path $PSScriptRoot "smoke-dxl-roundtrip.ps1"
$jobs = @{}
$next = 0

function Start-NsfJob([string]$Nsf) {
  $out = Join-Path $RepoRoot "ignore\roundtrip-bulk-$([IO.Path]::GetFileNameWithoutExtension($Nsf)).json"
  $argList = @(
    "-NoProfile", "-ExecutionPolicy", "Bypass",
    "-File", $smokeScript,
    "-NsfPath", $Nsf,
    "-TimeoutSec", "$TimeoutSec",
    "-MaxElementsPerChunk", "$MaxElementsPerChunk",
    "-CompareMode", $CompareMode,
    "-OutJson", $out
  )
  if ($SkipCertificateCheck) { $argList += "-SkipCertificateCheck" }
  if ($FailOnMissingDup) { $argList += "-FailOnMissingDup" }
  if ($SkipMissingDupBaseline) { $argList += "-SkipMissingDupBaseline" }
  $baseline = $MissingDupBaselineJson
  if (-not [string]::IsNullOrWhiteSpace($MissingDupBaselineDir)) {
    $stem = [IO.Path]::GetFileNameWithoutExtension($Nsf)
    $candidate = Join-Path $MissingDupBaselineDir ("roundtrip-bulk-" + $stem + ".json")
    if (Test-Path -LiteralPath $candidate) { $baseline = $candidate }
  }
  if (-not [string]::IsNullOrWhiteSpace($baseline)) {
    $argList += @("-MissingDupBaselineJson", $baseline)
  }
  Write-Host ""
  Write-Host ("################ START {0} ################" -f $Nsf)
  $p = Start-Process -FilePath "powershell.exe" -ArgumentList $argList -PassThru -WindowStyle Hidden `
    -RedirectStandardOutput (Join-Path $env:TEMP ("kyber-rt-" + [IO.Path]::GetFileNameWithoutExtension($Nsf) + ".out.log")) `
    -RedirectStandardError (Join-Path $env:TEMP ("kyber-rt-" + [IO.Path]::GetFileNameWithoutExtension($Nsf) + ".err.log"))
  return @{ nsf = $Nsf; proc = $p; out = $out }
}

while ($next -lt $queue.Count -or $jobs.Count -gt 0) {
  while ($jobs.Count -lt $Parallel -and $next -lt $queue.Count) {
    $nsf = $queue[$next]
    $next++
    $job = Start-NsfJob $nsf
    $jobs[$nsf] = $job
  }

  Start-Sleep -Seconds 2
  $finished = @()
  foreach ($nsf in @($jobs.Keys)) {
    $job = $jobs[$nsf]
    if (-not $job.proc.HasExited) { continue }
    $finished += $nsf
  }
  foreach ($nsf in $finished) {
    $job = $jobs[$nsf]
    $code = $job.proc.ExitCode
    $row = $null
    if (Test-Path $job.out) {
      try { $row = Get-Content $job.out -Raw | ConvertFrom-Json } catch {}
    }
    $summary += New-SmokeResultRow $nsf $code $row $false
    $absent = $(if ($null -ne $row.missingAbsentCount) { $row.missingAbsentCount } else { "?" })
    Write-Host ("################ DONE {0} exit={1} absent={2} importFailed={3} sec={4} ################" -f `
      $nsf, $code, $absent, $row.importFailed, $row.seconds)
    $outLog = Join-Path $env:TEMP ("kyber-rt-" + [IO.Path]::GetFileNameWithoutExtension($Nsf) + ".out.log")
    if (Test-Path $outLog) {
      Get-Content $outLog -Tail 8 | ForEach-Object { Write-Host "  $_" }
    }
    $jobs.Remove($nsf)
  }
}

if ($skippedCompleted -gt 0) {
  Write-Host ("SkipCompleted reused {0} clean prior {1} result(s)" -f $skippedCompleted, $CompareMode)
}

# Keep summary order close to original NSF list
$byNsf = @{}
foreach ($row in $summary) { $byNsf[$row.nsf] = $row }
$ordered = @()
foreach ($nsf in $nsfs) {
  if ($byNsf.ContainsKey($nsf)) { $ordered += $byNsf[$nsf] }
}
$summary = $ordered

Write-Host ""
Write-Host "======== ALL SUMMARY ========"
$summary | Format-Table -AutoSize | Out-String | Write-Host
$sumPath = Join-Path $RepoRoot "ignore\roundtrip-bulk-summary.json"
# -InputObject keeps a JSON array (PS 5.1 `$arr | ConvertTo-Json` can wrap as {value,Count}).
$json = ConvertTo-Json -InputObject @($summary) -Depth 6
[IO.File]::WriteAllText($sumPath, $json, [Text.UTF8Encoding]::new($false))
# Child powershell often reports ExitCode=$null even on success (DONE lines show "exit=").
# Prefer result JSON KPIs; only treat a numeric non-zero exit as a process fail.
$fail = @($summary | Where-Object {
  $exitBad = ($null -ne $_.exit -and "$($_.exit)" -ne "" -and [int]$_.exit -ne 0)
  $importBad = ($null -ne $_.importFailed -and [int]$_.importFailed -gt 0)
  $assertN = 0
  if ($null -ne $_.assertFail -and "$($_.assertFail)" -ne "") {
    try { $assertN = [int]$_.assertFail } catch { $assertN = 0 }
  }
  $absentN = 0
  if ($null -ne $_.missingAbsent -and "$($_.missingAbsent)" -ne "" -and "$($_.missingAbsent)" -ne "?") {
    try { $absentN = [int]$_.missingAbsent } catch { $absentN = 0 }
  }
  # Assert + dxl_changed fail the summary only in full mode; presence/import follow the release bar.
  $assertBad = ($CompareMode -eq "full" -and $assertN -gt 0)
  $dxlN = 0
  if ($null -ne $_.dxlChanged -and "$($_.dxlChanged)" -ne "") {
    try { $dxlN = [int]$_.dxlChanged } catch { $dxlN = 0 }
  }
  $dxlBad = ($CompareMode -eq "full" -and $dxlN -gt 0)
  $exitBad -or $importBad -or $assertBad -or $dxlBad -or (
    $CompareMode -ne "import" -and $absentN -gt 0
  )
})
Write-Host ("Wrote {0}  CompareMode={1}  Parallel={2}  failedOrImportIssues={3}/{4}" -f `
  $sumPath, $CompareMode, $Parallel, $fail.Count, $summary.Count)
