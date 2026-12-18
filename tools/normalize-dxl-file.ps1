<#
.SYNOPSIS
  Normalize one DXL file with tools/Normalize-Dxl.ps1 (stdout). Used by DesignDiffPsParityTest.
#>
param(
  [Parameter(Mandatory = $true)]
  [string]$Path
)

$ErrorActionPreference = "Stop"
. (Join-Path $PSScriptRoot "Normalize-Dxl.ps1")
$raw = Get-Content -LiteralPath $Path -Raw -Encoding UTF8
# PowerShell may emit UTF-16; force UTF-8 bytes to stdout for Java.
$normalized = Normalize-Dxl $raw
$utf8 = New-Object System.Text.UTF8Encoding $false
[Console]::OutputEncoding = $utf8
[Console]::Out.Write($normalized)
