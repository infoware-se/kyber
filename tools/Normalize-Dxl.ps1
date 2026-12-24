# Shared DXL normalizer for CompareMode=full / DesignDiff parity.
# Dot-source from smoke-dxl-roundtrip.ps1 and triage scripts.
# Keep in sync with DesignDiff.normalizeForDiff (Java).
#
# Strip list borrows from:
# - OpenNTF Swiper DXLClean.xsl (Apache-2.0) — noteinfo/signer, replicaid/version/
#   designerversion/maintenanceversion, agent rundata/designchange, $…_O script-object
#   items, $$ScriptName / $DesignerVersion / $FileModDT / $EditFilePath, formatnoteid, …
#   https://github.com/camac/Swiper (org.openntf.swiper/.../DXLClean.xsl)
# - HCL Domino CompareDBs export options — hide item sign bit, hide fromtemplate,
#   omit signatures/UNIDs (see CompareDBs NTF docs).
# Plus Kyber RT-specific Domino rewrite noise (empty pardef injection, alias=name, …).

function Get-DxlTagEnd([string]$Text, [int]$Lt) {
  if ($Lt -lt 0 -or $Lt -ge $Text.Length -or $Text[$Lt] -ne '<') { return -1 }
  $quote = [char]0
  for ($i = $Lt + 1; $i -lt $Text.Length; $i++) {
    $c = $Text[$i]
    if ($quote -ne [char]0) {
      if ($c -eq $quote) { $quote = [char]0 }
      continue
    }
    if ($c -eq "'" -or $c -eq '"') { $quote = $c; continue }
    if ($c -eq '>') { return $i }
  }
  return -1
}

function Get-DxlTagName([string]$Tag) {
  if ([string]::IsNullOrEmpty($Tag) -or $Tag.Length -lt 2 -or $Tag[0] -ne '<') { return "" }
  $i = 1
  if ($Tag[$i] -eq '/') { $i++ }
  $start = $i
  while ($i -lt $Tag.Length) {
    $c = $Tag[$i]
    if ($c -eq '>' -or $c -eq '/' -or [char]::IsWhiteSpace($c)) { break }
    $i++
  }
  return $Tag.Substring($start, $i - $start)
}

function Test-DxlCloseTag([string]$Tag) { return $Tag.StartsWith('</') }
function Test-DxlSpecialTag([string]$Tag) {
  return $Tag.Length -gt 1 -and ($Tag[1] -eq '?' -or $Tag[1] -eq '!')
}
function Test-DxlSelfClosing([string]$Tag) {
  if ($Tag.Length -lt 3) { return $false }
  $i = $Tag.Length - 2
  while ($i -gt 0 -and [char]::IsWhiteSpace($Tag[$i])) { $i-- }
  return $Tag[$i] -eq '/'
}

function Convert-DxlTags([string]$Text, [scriptblock]$Rewrite) {
  if ([string]::IsNullOrEmpty($Text)) { return $Text }
  $sb = New-Object System.Text.StringBuilder $Text.Length
  $pos = 0
  while ($pos -lt $Text.Length) {
    $lt = $Text.IndexOf('<', $pos)
    if ($lt -lt 0) { [void]$sb.Append($Text.Substring($pos)); break }
    [void]$sb.Append($Text.Substring($pos, $lt - $pos))
    $gt = Get-DxlTagEnd $Text $lt
    if ($gt -lt 0) { [void]$sb.Append($Text.Substring($lt)); break }
    [void]$sb.Append((& $Rewrite $Text.Substring($lt, $gt - $lt + 1)))
    $pos = $gt + 1
  }
  return $sb.ToString()
}

function Remove-DxlQuotedAttrs([string]$Tag, [string[]]$Names) {
  if ((Test-DxlCloseTag $Tag) -or (Test-DxlSpecialTag $Tag)) { return $Tag }
  $name = Get-DxlTagName $Tag
  if ($name -notmatch '^[A-Za-z][A-Za-z0-9]*$') { return $Tag }
  $want = @{}
  foreach ($n in $Names) { $want[$n.ToLowerInvariant()] = $true }
  $sb = New-Object System.Text.StringBuilder $Tag.Length
  [void]$sb.Append('<')
  $i = 1
  while ($i -lt $Tag.Length -and -not [char]::IsWhiteSpace($Tag[$i]) -and $Tag[$i] -ne '>' -and $Tag[$i] -ne '/') {
    [void]$sb.Append($Tag[$i]); $i++
  }
  while ($i -lt $Tag.Length) {
    $wsStart = $i
    while ($i -lt $Tag.Length -and [char]::IsWhiteSpace($Tag[$i])) { $i++ }
    if ($i -ge $Tag.Length -or $Tag[$i] -eq '>' -or ($Tag[$i] -eq '/' -and ($i + 1) -lt $Tag.Length -and $Tag[$i + 1] -eq '>')) {
      [void]$sb.Append($Tag.Substring($wsStart))
      return $sb.ToString()
    }
    $nameStart = $i
    while ($i -lt $Tag.Length -and $Tag[$i] -ne '=' -and -not [char]::IsWhiteSpace($Tag[$i]) -and $Tag[$i] -ne '>' -and $Tag[$i] -ne '/') { $i++ }
    $attr = $Tag.Substring($nameStart, $i - $nameStart)
    $afterName = $i
    while ($i -lt $Tag.Length -and [char]::IsWhiteSpace($Tag[$i])) { $i++ }
    $quoted = $false
    $attrEnd = $afterName
    if ($i -lt $Tag.Length -and $Tag[$i] -eq '=') {
      $afterEq = $i + 1
      while ($afterEq -lt $Tag.Length -and [char]::IsWhiteSpace($Tag[$afterEq])) { $afterEq++ }
      if ($afterEq -lt $Tag.Length -and ($Tag[$afterEq] -eq "'" -or $Tag[$afterEq] -eq '"')) {
        $q = $Tag[$afterEq]
        $valueEnd = $afterEq + 1
        while ($valueEnd -lt $Tag.Length -and $Tag[$valueEnd] -ne $q) { $valueEnd++ }
        if ($valueEnd -lt $Tag.Length) { $quoted = $true; $attrEnd = $valueEnd + 1 }
      }
    }
    if ($quoted -and $want.ContainsKey($attr.ToLowerInvariant())) {
      $i = $attrEnd
    } else {
      $end = if ($quoted) { $attrEnd } else { $afterName }
      [void]$sb.Append($Tag.Substring($wsStart, $end - $wsStart))
      $i = $end
    }
  }
  return $sb.ToString()
}

function Remove-DxlVolatileAttrs([string]$Text, [string[]]$Names) {
  return Convert-DxlTags $Text { param($tag) Remove-DxlQuotedAttrs $tag $Names }
}

function Remove-DxlSectionTitlePardef([string]$Text) {
  return Convert-DxlTags $Text {
    param($tag)
    if ((Test-DxlCloseTag $tag) -or (Test-DxlSpecialTag $tag)) { return $tag }
    if ((Get-DxlTagName $tag) -ine 'sectiontitle') { return $tag }
    return Remove-DxlQuotedAttrs $tag @('pardef')
  }
}

function Convert-DxlEmptyElementPairs([string]$Text) {
  if ([string]::IsNullOrEmpty($Text)) { return $Text }
  $sb = New-Object System.Text.StringBuilder $Text.Length
  $pos = 0
  while ($pos -lt $Text.Length) {
    $lt = $Text.IndexOf('<', $pos)
    if ($lt -lt 0) { [void]$sb.Append($Text.Substring($pos)); break }
    [void]$sb.Append($Text.Substring($pos, $lt - $pos))
    $gt = Get-DxlTagEnd $Text $lt
    if ($gt -lt 0) { [void]$sb.Append($Text.Substring($lt)); break }
    $open = $Text.Substring($lt, $gt - $lt + 1)
    $name = Get-DxlTagName $open
    if ((Test-DxlCloseTag $open) -or (Test-DxlSpecialTag $open) -or (Test-DxlSelfClosing $open) -or ($name -notmatch '^[A-Za-z][A-Za-z0-9]*$')) {
      [void]$sb.Append($open)
      $pos = $gt + 1
      continue
    }
    $after = $gt + 1
    while ($after -lt $Text.Length -and [char]::IsWhiteSpace($Text[$after])) { $after++ }
    if ($after -lt $Text.Length -and $Text[$after] -eq '<') {
      $closeGt = Get-DxlTagEnd $Text $after
      if ($closeGt -gt 0) {
        $close = $Text.Substring($after, $closeGt - $after + 1)
        if ((Test-DxlCloseTag $close) -and ((Get-DxlTagName $close) -ieq $name)) {
          $interior = $open.Substring(1 + $name.Length, $open.Length - 2 - $name.Length)
          [void]$sb.Append('<' + $name + $interior + '/>')
          $pos = $closeGt + 1
          continue
        }
      }
    }
    [void]$sb.Append($open)
    $pos = $gt + 1
  }
  return $sb.ToString()
}

function Remove-DxlFormulaDntRem([string]$Text) {
  if ([string]::IsNullOrEmpty($Text)) { return $Text }
  $sb = New-Object System.Text.StringBuilder $Text.Length
  $pos = 0
  while ($pos -lt $Text.Length) {
    $rem = $Text.IndexOf('REM', $pos, [StringComparison]::OrdinalIgnoreCase)
    if ($rem -lt 0) { [void]$sb.Append($Text.Substring($pos)); break }
    [void]$sb.Append($Text.Substring($pos, $rem - $pos))
    $i = $rem + 3
    while ($i -lt $Text.Length -and [char]::IsWhiteSpace($Text[$i])) { $i++ }
    if ($i -ge $Text.Length -or $Text[$i] -ne '{') {
      [void]$sb.Append($Text.Substring($rem, 3)); $pos = $rem + 3; continue
    }
    $end = Get-DxlFormulaDntEnd $Text $i
    if ($end -lt 0) {
      [void]$sb.Append($Text.Substring($rem, 3)); $pos = $rem + 3; continue
    }
    $pos = $end
  }
  return $sb.ToString()
}

function Test-DxlWordChar([char]$C) {
  return [char]::IsLetterOrDigit($C) -or $C -eq '_'
}

function Get-DxlFormulaDntEnd([string]$Text, [int]$OpenBrace) {
  $saw = $false
  $i = $OpenBrace + 1
  while ($i -lt $Text.Length) {
    $c = $Text[$i]
    if ($c -eq '<') {
      $gt = Get-DxlTagEnd $Text $i
      if ($gt -lt 0) { return -1 }
      $i = $gt + 1
      continue
    }
    if ($c -eq '}') {
      $after = $i + 1
      while ($after -lt $Text.Length -and [char]::IsWhiteSpace($Text[$after])) { $after++ }
      if ($saw -and $after -lt $Text.Length -and $Text[$after] -eq ';') {
        $after++
        while ($after -lt $Text.Length -and [char]::IsWhiteSpace($Text[$after])) { $after++ }
        return $after
      }
      return -1
    }
    if (-not $saw -and ($i + 3) -le $Text.Length -and $Text.Substring($i, 3) -ieq 'DNT') {
      $beforeOk = ($i -eq 0) -or -not (Test-DxlWordChar $Text[$i - 1])
      $afterOk = (($i + 3) -eq $Text.Length) -or -not (Test-DxlWordChar $Text[$i + 3])
      if ($beforeOk -and $afterOk) { $saw = $true; $i += 3; continue }
    }
    $i++
  }
  return -1
}

function Remove-DxlFormulaLeadingRemLines([string]$Text) {
  if ([string]::IsNullOrEmpty($Text)) { return $Text }
  $sb = New-Object System.Text.StringBuilder $Text.Length
  $pos = 0
  while ($pos -lt $Text.Length) {
    $formula = $Text.IndexOf('<formula>', $pos, [StringComparison]::OrdinalIgnoreCase)
    if ($formula -lt 0) { [void]$sb.Append($Text.Substring($pos)); break }
    $after = $formula + 9
    [void]$sb.Append($Text.Substring($pos, $after - $pos))
    $i = $after
    while ($i -lt $Text.Length) {
      $line = $i
      while ($line -lt $Text.Length -and ($Text[$line] -eq ' ' -or $Text[$line] -eq "`t")) { $line++ }
      if (($line + 3) -gt $Text.Length -or $Text.Substring($line, 3) -ine 'REM') { break }
      $afterRem = $line + 3
      if ($afterRem -lt $Text.Length -and (Test-DxlWordChar $Text[$afterRem])) { break }
      $nl = $Text.IndexOf("`n", $afterRem)
      if ($nl -lt 0) { break }
      $i = $nl + 1
    }
    $pos = $i
  }
  return $sb.ToString()
}

function Remove-DxlEmptyPars([string]$Text) {
  if ([string]::IsNullOrEmpty($Text)) { return $Text }
  $sb = New-Object System.Text.StringBuilder $Text.Length
  $pos = 0
  while ($pos -lt $Text.Length) {
    $lt = $Text.IndexOf('<par', $pos, [StringComparison]::OrdinalIgnoreCase)
    if ($lt -lt 0) { [void]$sb.Append($Text.Substring($pos)); break }
    if (($lt + 4) -lt $Text.Length -and [char]::IsLetterOrDigit($Text[$lt + 4])) {
      [void]$sb.Append($Text.Substring($pos, $lt + 4 - $pos)); $pos = $lt + 4; continue
    }
    [void]$sb.Append($Text.Substring($pos, $lt - $pos))
    $gt = Get-DxlTagEnd $Text $lt
    if ($gt -lt 0) { [void]$sb.Append($Text.Substring($lt)); break }
    $open = $Text.Substring($lt, $gt - $lt + 1)
    if (Test-DxlSelfClosing $open) {
      [void]$sb.Append($open); $pos = $gt + 1; continue
    }
    $i = $gt + 1
    while ($i -lt $Text.Length -and [char]::IsWhiteSpace($Text[$i])) { $i++ }
    if (($i + 4) -le $Text.Length -and $Text.Substring($i, 4) -ieq '<run') {
      $runGt = Get-DxlTagEnd $Text $i
      if ($runGt -gt 0 -and -not (Test-DxlSelfClosing $Text.Substring($i, $runGt - $i + 1))) {
        $afterRun = $runGt + 1
        while ($afterRun -lt $Text.Length -and [char]::IsWhiteSpace($Text[$afterRun])) { $afterRun++ }
        if (($afterRun + 6) -le $Text.Length -and $Text.Substring($afterRun, 6) -ieq '</run>') {
          $i = $afterRun + 6
          while ($i -lt $Text.Length -and [char]::IsWhiteSpace($Text[$i])) { $i++ }
        }
      }
    }
    if (($i + 6) -le $Text.Length -and $Text.Substring($i, 6) -ieq '</par>') {
      $pos = $i + 6
      continue
    }
    [void]$sb.Append($open)
    $pos = $gt + 1
  }
  return $sb.ToString()
}

function Convert-DxlLotusScript([string]$Text) {
  if ([string]::IsNullOrEmpty($Text)) { return $Text }
  $sb = New-Object System.Text.StringBuilder $Text.Length
  $pos = 0
  while ($pos -lt $Text.Length) {
    $lt = $Text.IndexOf('<lotusscript', $pos, [StringComparison]::OrdinalIgnoreCase)
    if ($lt -lt 0) { [void]$sb.Append($Text.Substring($pos)); break }
    [void]$sb.Append($Text.Substring($pos, $lt - $pos))
    $gt = Get-DxlTagEnd $Text $lt
    if ($gt -lt 0) { [void]$sb.Append($Text.Substring($lt)); break }
    $open = $Text.Substring($lt, $gt - $lt + 1)
    if (Test-DxlSelfClosing $open) { [void]$sb.Append($open); $pos = $gt + 1; continue }
    $close = $Text.IndexOf('</lotusscript>', $gt + 1, [StringComparison]::OrdinalIgnoreCase)
    if ($close -lt 0) { [void]$sb.Append($Text.Substring($lt)); break }
    [void]$sb.Append($open)
    [void]$sb.Append((Invoke-NormalizeLotusScriptBody $Text.Substring($gt + 1, $close - $gt - 1)))
    [void]$sb.Append($Text.Substring($close, 14))
    $pos = $close + 14
  }
  return $sb.ToString()
}

function Normalize-Dxl([string]$Dxl) {
  if ([string]::IsNullOrWhiteSpace($Dxl)) { return "" }
  $s = $Dxl
  $s = [regex]::Replace($s, '<\?xml[^?]*\?>', '', 'IgnoreCase')
  $s = [regex]::Replace($s, '<!DOCTYPE[^>]*>', '', 'IgnoreCase')

  # Volatile / identity attrs (Swiper root attrs + CompareDBs UNID/signer noise).
  # Scope to XML tags only — bare \s+replicaid= would eat Lotus formula text ReplicaID="".
  $volatileAttrs = @(
      'replicaid', 'noteid', 'unid', 'sequence', 'updatedby', 'wassignedby',
      'lastmodified', 'lastaccessed', 'created', 'modified', 'revision',
      'designerversion', 'fromtemplate', 'templatemodifiedtime', 'database',
      'adminserver', 'noquery', 'path', 'formatnoteid', 'codepath',
      'maintenanceversion', 'version', 'sign', 'summary', 'conflictaction',
      'prevtype', 'nexttype', 'afterparcount', 'aftercontainercount', 'afterbegincount',
      'rightmargin', 'repeat', 'controlbgcolor', 'headerbgcolor', 'marginbgcolor',
      'dbid', 'percentused', 'numberofdocuments', 'diskspace', 'odsversion',
      'maxid'
    )
  $s = Remove-DxlVolatileAttrs $s $volatileAttrs
  # Domino injects table leftmargin='0' when source omitted it
  $s = [regex]::Replace($s, "\s+leftmargin=(['""])0(?:\.0+)?(?:in|px)?\1", '', 'IgnoreCase')
  # Domino injects table widthtype='fitmargins' (iwaredir RTL help / AutoLogin)
  $s = [regex]::Replace($s, "\s+widthtype=(['""])fitmargins\1", '', 'IgnoreCase')
  # Domino may wrap siblings into <region> (self-close region + picture → picture inside region)
  $s = [regex]::Replace($s, '(?i)<region\b(?:[^>/]|/(?!>))*/>', '')
  $s = [regex]::Replace($s, '(?i)<region\b[^>]*>', '')
  $s = [regex]::Replace($s, '(?i)</region>', '')
  # Domino injects default false/zero view(folder) chrome attrs when source omitted them
  foreach ($attr in @(
      'allowcustomizations', 'allownewdocuments', 'boldunreadrows',
      'evaluateactions', 'hidemarginborder', 'hidedetailrows'
    )) {
    $s = [regex]::Replace($s, "\s+$attr=(['""])false\1", '', 'IgnoreCase')
  }
  $s = [regex]::Replace($s, "\s+marginwidth=(['""])0(?:\.0+)?(?:px|in)?\1", '', 'IgnoreCase')
  # Domino injects bgcolor='system' on empty <actionbuttonstyle/>
  $s = [regex]::Replace($s, "(<actionbuttonstyle\b[^>]*?)\s+bgcolor=(['""])system\2", '$1', 'IgnoreCase')
  # Domino injects v3/v4strict hide tokens alone or mixed (hide='web' → hide='web v3')
  $s = Invoke-StripHideV3V4Tokens $s

  foreach ($tag in @(
      'noteinfo', 'revisions', 'updatedby', 'wassignedby', 'revision', 'creation', 'modified',
      'lastmodified', 'lastaccessed', 'logentry', 'designchange', 'rundata', 'agentmodified',
      'datamodified', 'designmodified'
    )) {
    $s = [regex]::Replace($s, "(?is)<$tag\b[^>]*>.*?</$tag>", '', 'IgnoreCase')
    $s = [regex]::Replace($s, "(?is)<$tag\b[^>]*/\s*>", '', 'IgnoreCase')
  }

  # Swiper: Designer / compile artifacts
  foreach ($item in @(
      '\$DesignerBuild', '\$\$ScriptName', '\$UpdatedBy', '\$Revisions',
      '\$DesignerVersion', '\$TemplateServerName', '\$ScriptLib_error',
      '\$FileModDT', '\$EditFilePath', '\$FormulaClass', '\$Form_RepId',
      '\$Readers', '\$ClassIndexItem', '\$ClassData\d*', '\$ClassSize\d*',
      '\$FileSize', '\$FILE', '\$LANGUAGE', '\$Flags', '\$AssistVersion'
    )) {
    $s = [regex]::Replace($s, "(?is)<item\s+name=(['""])$item\1[^>]*>.*?</item>", '', 'IgnoreCase')
    $s = [regex]::Replace($s, "(?is)<item\s+name=(['""])$item\1[^>]*/\s*>", '', 'IgnoreCase')
  }
  # Swiper: $Field_O script-object items (not source — reorder/regenerate on compile)
  $s = [regex]::Replace(
    $s,
    '(?is)<item\s+name=([''"])\$[^''"]*_O\1[^>]*(?:/>|>.*?</item>)',
    ''
  )

  # Whitespace inside tags + stable attribute order (Domino reorders attrs)
  $s = Convert-DxlTags $s {
    param($raw)
    $tag = (($raw -replace '[\t\r\n]+', ' ') -replace ' {2,}', ' ')
    $tag = [regex]::Replace($tag, '\s+/>', '/>')
    $tag = [regex]::Replace($tag, '\s+>', '>')
    return Invoke-SortTagAttributes $tag
  }
  $s = [regex]::Replace($s, '>\s+<', '><')
  $s = [regex]::Replace($s, '\s+(</)', '$1')

  # Binary payload wrapping often differs only by newlines
  $sb2 = New-Object System.Text.StringBuilder ($s.Length)
  $pos = 0
  $binRe = [regex]'(?is)(<(?:gif|png|jpeg|jpg|filedata|imagedata)\b[^>]*>)(.*?)(</(?:gif|png|jpeg|jpg|filedata|imagedata)>)'
  foreach ($m in $binRe.Matches($s)) {
    if ($m.Index -gt $pos) { [void]$sb2.Append($s.Substring($pos, $m.Index - $pos)) }
    [void]$sb2.Append($m.Groups[1].Value)
    [void]$sb2.Append(($m.Groups[2].Value -replace '\s', ''))
    [void]$sb2.Append($m.Groups[3].Value)
    $pos = $m.Index + $m.Length
  }
  if ($pos -lt $s.Length) { [void]$sb2.Append($s.Substring($pos)) }
  $s = $sb2.ToString()

  # Domino drops REM {DNT}; — strip before trivial hidewhen so REM+UNID="" matches post-import.
  # Never use [^\n]* without requiring a newline after whitespace collapse.
  $s = [regex]::Replace($s, '(?is)<nonxmlchar\b[^>]*(?:/>|>\s*</nonxmlchar>)', '')
  $s = Remove-DxlFormulaDntRem $s
  $s = [regex]::Replace($s, '(?is)(?:T\};?)+(?=</formula>)', '')
  $s = Remove-DxlFormulaLeadingRemLines $s
  $s = [regex]::Replace($s, '(?is)(<formula\b[^>]*>)\s+', '$1')
  $s = [regex]::Replace($s, '(?is)\s+(</formula>)', '$1')
  # Empty / trivial UNID="" hidewhen before empty-pardef collapse so shells match bare pardefs
  $s = [regex]::Replace($s, '(?is)<code\b[^>]*\bevent=([''"])hidewhen\1[^>]*>\s*<formula\b[^>]*>\s*</formula>\s*</code>', '')
  $s = [regex]::Replace($s, '(?is)<code\b[^>]*\bevent=([''"])hidewhen\1[^>]*>\s*<formula\b[^>]*>\s*UNID\s*=\s*""\s*</formula>\s*</code>', '')

  # Domino injects keeptogether/keepwithnext on empty pardefs — strip before collapse
  $s = [regex]::Replace($s, "\s+keep(?:together|withnext)=(['""])[^'""]*\1", '', 'IgnoreCase')
  # Domino rewrites tablecolumn widths/counts; wraps orphan pars in tablecell; expands doclink
  $s = [regex]::Replace($s, '(?is)<tablecolumn\b[^>]*(?:/>|>\s*</tablecolumn>)', '')
  $s = [regex]::Replace($s, '(?is)<tablecell\b[^>]*>', '')
  $s = [regex]::Replace($s, '(?is)</tablecell>', '')
  $s = [regex]::Replace($s, '(?is)<doclink\b[^>]*>', '')
  $s = [regex]::Replace($s, '(?is)</doclink>', '')
  # Domino remaps sectiontitle pardef= to a different style id
  $s = Remove-DxlSectionTitlePardef $s

  # Collapse empty <pardef id='N'/> (Domino injects these) BEFORE id remap so numbering stays stable
  $s = Invoke-CollapseEmptyPardefs $s

  # Remap remaining pardef/par ids to first-seen order
  $idMap = @{}
  $nextId = 1
  foreach ($m in [regex]::Matches($s, "(?i)<pardef\b[^>]*\bid=(['""])([^'""]+)\1")) {
    $raw = $m.Groups[2].Value
    if (-not $idMap.ContainsKey($raw)) {
      $idMap[$raw] = [string]$nextId
      $nextId++
    }
  }
  if ($idMap.Count -gt 0) {
    $s = Invoke-RemapAttrValues $s '(?i)(<pardef\b[^>]*\bid=)([''"])([^''"]+)\2' $idMap
    $s = Invoke-RemapAttrValues $s '(?i)(<par\b[^>]*\bdef=)([''"])([^''"]+)\2' $idMap
    $s = Invoke-RemapAttrValues $s '(?i)(\bpardef=)([''"])([^''"]+)\2' $idMap
  }

  $s = [regex]::Replace($s, "(?i)(<font\b[^>]*?)\s+size=(['""])9pt\2", '$1')
  $s = [regex]::Replace($s, "(?is)<font\b[^>]*\bsize=(['""])0pt\1[^>]*/\s*>", '')
  # Domino remaps familyid 0→platform and injects pitch='variable'
  $s = [regex]::Replace($s, "\s+familyid=(['""])[^'""]*\1", '', 'IgnoreCase')
  $s = [regex]::Replace($s, "\s+pitch=(['""])[^'""]*\1", '', 'IgnoreCase')
  $s = [regex]::Replace($s, "(?is)<font\s*/>", '')
  $s = [regex]::Replace($s, "(?is)<run\b[^>]*>\s*<font\b[^>]*/\s*>\s*</run>", '')
  $s = [regex]::Replace($s, "(?is)<background\b[^>]*/\s*>", '')
  $s = [regex]::Replace($s, "(?is)<cellbackground\b[^>]*/\s*>", '')
  $s = [regex]::Replace($s, "(?is)<cellbackground\b[^>]*>\s*</cellbackground>", '')
  $s = [regex]::Replace($s, "(?i)(<outlineentry\b[^>]*?)\s+type=(['""])[^'""]*\2", '$1')
  $s = [regex]::Replace($s, '(?is)<frameset(\b[^>]*)>\s*</frameset>', '<frameset$1/>')
  $s = [regex]::Replace($s, "color=(['""])(?:gray|#80807[fF])\1", 'color=$1gray$1')
  # Domino remaps designer pale-cyan button text #d0fff7 → #e0ffff
  $s = [regex]::Replace($s, "color=(['""])#d0fff7\1", 'color=$1#e0ffff$1', 'IgnoreCase')
  # Domino remaps designer blue #0066b3 → #0060a0
  $s = [regex]::Replace($s, "color=(['""])#0066b3\1", 'color=$1#0060a0$1', 'IgnoreCase')
  # Domino remaps designer ice-blue #edf5ff → #e0f1ff (pubnames)
  $s = [regex]::Replace($s, "color=(['""])#edf5ff\1", 'color=$1#e0f1ff$1', 'IgnoreCase')
  $s = [regex]::Replace($s, '\s+itemname=([''"])\$\d+\1', '')
  $s = [regex]::Replace(
    $s,
    '(?is)<item\s+name=([''"])\$FormulaTV\1[^>]*(?:/>|>\s*(?:<text\s*/>|<text>\s*</text>)?\s*</item>)',
    ''
  )
  $s = [regex]::Replace($s, "alias=(['""])(?:\d+\.\d+\|)+", 'alias=$1')
  $s = [regex]::Replace($s, "\s+kind=(['""])editable\1", '')
  # Domino rewrites computedfordisplay ↔ computedwhencomposed on some fields
  $s = [regex]::Replace($s, "\s+kind=(['""])computedfordisplay\1", ' kind=$1computedwhencomposed$1', 'IgnoreCase')
  # Agent flags Domino drops
  $s = [regex]::Replace($s, "\s+(?:formulatype|unrestrictedoperations)=(['""])[^'""]*\1", '', 'IgnoreCase')
  foreach ($attr in @(
      'dateformat', 'dateseparator1', 'dateseparator2', 'dateseparator3',
      'timeseparator', 'fourdigityearfor21stcentury', 'calendar',
      'dayformat', 'monthformat', 'yearformat', 'weekdayformat', 'preference'
    )) {
    $s = [regex]::Replace($s, "\s+$attr\s*=\s*(['""])[^'""]*\1", '', 'IgnoreCase')
  }
  # Domino drops entire <datetimeformat …/> under date fields (EnrollCADialog)
  $s = [regex]::Replace($s, '(?i)<datetimeformat\b(?:[^>/]|/(?!>))*/>', '')
  $s = [regex]::Replace($s, '(?is)<datetimeformat\b[^>]*>\s*</datetimeformat>', '')
  foreach ($tag in @('compositedata', 'rawitemdata', 'javaresource')) {
    $s = [regex]::Replace($s, "(?is)<$tag\b[^>]*>.*?</$tag>", "<$tag/>")
    $s = [regex]::Replace($s, "(?is)<$tag\b[^>]*/\s*>", "<$tag/>")
  }
  # Empty <compositedata/> is opaque noise Domino injects/drops between runs
  $s = [regex]::Replace($s, '(?i)<compositedata\s*/>', '')
  # After opaque collapse, empty <javaresource/> counts still drift (mtstore)
  $s = [regex]::Replace($s, '(?i)<javaresource\s*/>', '')
  # Domino drops default columns='1' on <keywords> (domadmin Load Balancing Options)
  $s = [regex]::Replace($s, '(?is)(<keywords\b[^>]*?)\s+columns=([''"])1\2', '$1')
  # Empty href='' Domino drops; imagename='' or generated kyberimg…; htmlid often dropped
  $s = [regex]::Replace($s, "\s+href=(['""])\1", '', 'IgnoreCase')
  $s = [regex]::Replace($s, "\s+imagename=(['""])[^'""]*\1", '', 'IgnoreCase')
  # Domino may drop default='true' on hide-client sibling forms
  $s = [regex]::Replace($s, "\s+default=(['""])true\1", '', 'IgnoreCase')
  $s = [regex]::Replace($s, "\s+showinmenu=(['""])[^'""]*\1", '', 'IgnoreCase')
  $s = [regex]::Replace($s, "\s+extattrs=(['""])[^'""]*\1", '', 'IgnoreCase')
  $s = [regex]::Replace($s, "\s+htmltitle=(['""])[^'""]*\1", '', 'IgnoreCase')
  $s = [regex]::Replace($s, "\s+showinmobileswiperight=(['""])[^'""]*\1", '', 'IgnoreCase')
  $s = [regex]::Replace($s, "\s+htmlid=(['""])[^'""]*\1", '', 'IgnoreCase')
  # Drop 'sign' from file flags (sign storedindoc → storedindoc)
  $s = [regex]::Replace($s, "(?i)\s+flags=(['""])([^'""]*)\1", {
    param($m)
    $q = $m.Groups[1].Value
    $kept = @()
    foreach ($tok in ($m.Groups[2].Value -split '\s+')) {
      if (-not $tok) { continue }
      if ($tok.Equals('sign', [StringComparison]::OrdinalIgnoreCase)) { continue }
      $kept += $tok
    }
    if ($kept.Count -eq 0) { return '' }
    return (" flags={0}{1}{0}" -f $q, ($kept -join ' '))
  })
  # Domino drops Notes-client onSelect/onBlur/onClick JS; also drops some for='web' onClick (iNotes)
  $s = [regex]::Replace(
    $s,
    '(?is)<code\b(?=[^>]*\bevent=([''"])(?:onSelect|onBlur|onClick)\1)(?=[^>]*\bfor=([''"])(?:client|web)\2)[^>]*>\s*<javascript\b[^>]*>.*?</javascript>\s*</code>',
    '')
  $s = [regex]::Replace($s, '(?is)<break\b[^>]*(?:/>|>\s*</break>)', '')
  # Domino drops orphan <border …/> chrome (admincentral before subformref)
  $s = [regex]::Replace($s, '(?is)<border\b[^>]*(?:/>|>\s*</border>)', '')

  # Domino wraps RTL punctuation in <run readingorder='righttoleft'> on Arabic forms
  $s = [regex]::Replace($s, '(?is)<run\b([^>]*)>(.*?)</run>', {
      param($m)
      $attrs = $m.Groups[1].Value
      if ($attrs -notmatch '(?i)\breadingorder\s*=') { return $m.Value }
      $rest = [regex]::Replace($attrs, "\s+readingorder=(['`"])[^'`"]*\1", '', 'IgnoreCase').Trim()
      if ($rest -eq '') { return $m.Groups[2].Value }
      return $m.Value
    })

  # Empty paragraph / run shells Domino drops or injects
  $s = [regex]::Replace($s, '(?is)<par\b[^>]*/\s*>', '')
  $s = Remove-DxlEmptyPars $s
  $s = [regex]::Replace($s, '(?is)<run\b[^>]*>\s*</run>', '')
  # Empty opaque rawitemdata items (non-_O) Domino reorders
  $s = [regex]::Replace($s, '(?is)<item\b[^>]*>\s*<rawitemdata\s*/>\s*</item>', '')
  $s = [regex]::Replace($s, '(?is)<item\b[^>]*>\s*<rawitemdata\b[^>]*>\s*</rawitemdata>\s*</item>', '')
  # Empty web/javascript / lotusscript code shells Domino drops on import
  $s = [regex]::Replace($s, '(?is)<code\b[^>]*>\s*<javascript\b[^>]*>\s*</javascript>\s*</code>', '')
  $s = [regex]::Replace($s, '(?is)<javascript\b[^>]*>\s*</javascript>', '')
  $s = [regex]::Replace($s, '(?is)<code\b[^>]*>\s*<lotusscript\b[^>]*(?:/>|>\s*</lotusscript>)\s*</code>', '')
  $s = [regex]::Replace($s, '(?is)<lotusscript\b[^>]*(?:/>|>\s*</lotusscript>)', '')
  $s = [regex]::Replace($s, '(?is)<popuptext\s*/>', '')
  # Domino drops web <javascript> that is actually Java (e.g. ($Replication) Check Syntax)
  $s = [regex]::Replace(
      $s,
      '(?is)<code\b[^>]*\bfor=([''"])web\1[^>]*>\s*<javascript\b[^>]*>\s*import\s+java\b.*?</javascript>\s*</code>',
      '')

  # Empty open/close ↔ self-close (actionbarstyle height='…'></…> vs …/>)
  $s = Convert-DxlEmptyElementPairs $s
  # Domino drops empty <globals/> after empty declarations lotusscript is stripped
  $s = [regex]::Replace($s, '(?i)<globals\s*/>', '')
  $s = [regex]::Replace($s, '(?is)<globals\b[^>]*>\s*</globals>', '')
  # Domino injects midnight <endtime> on agent schedules
  $s = [regex]::Replace(
    $s,
    '(?is)<endtime\b[^>]*>\s*<datetime\b[^>]*>\s*T000000(?:,0+)?\s*</datetime>\s*</endtime>',
    '')
  # Domino folds LotusScript identifier case; keep "…" string literals
  $s = Convert-DxlLotusScript $s

  # Soft-identity RT rewrites aliases (AliasCollisionFix / HideVariantFix) — drop for identity
  $s = [regex]::Replace($s, "\s+alias=(['""])[^'""]*\1", '')
  $s = Invoke-TrimNameAliasValues $s
  # LocalDomainServers cannot be removed, so ACL re-add cannot restore source entry order.
  $s = Invoke-SortAclEntries $s
  $s = ($s -replace "`r`n", "`n") -replace "`r", "`n"
  return $s.Trim()
}

function Invoke-NormalizeLotusScriptBody([string]$Body) {
  $out = New-Object System.Text.StringBuilder ($Body.Length)
  $inQuote = $false
  $inBrace = $false
  $inPipe = $false
  $prevSpace = $false
  for ($i = 0; $i -lt $Body.Length; $i++) {
    $c = $Body[$i]
    if ($inQuote) {
      [void]$out.Append($c)
      $prevSpace = $false
      if ($c -eq '"') {
        if (($i + 1) -lt $Body.Length -and $Body[$i + 1] -eq '"') {
          [void]$out.Append('"')
          $i++
        } else {
          $inQuote = $false
        }
      }
    } elseif ($inPipe) {
      [void]$out.Append($c)
      $prevSpace = $false
      if ($c -eq '|') {
        if (($i + 1) -lt $Body.Length -and $Body[$i + 1] -eq '|') {
          [void]$out.Append('|')
          $i++
        } else {
          $inPipe = $false
        }
      }
    } elseif ($inBrace) {
      [void]$out.Append($c)
      $prevSpace = $false
      if ($c -eq '}') {
        if (($i + 1) -lt $Body.Length -and $Body[$i + 1] -eq '}') {
          [void]$out.Append('}')
          $i++
        } else {
          $inBrace = $false
        }
      }
    } elseif ($c -eq '"') {
      $inQuote = $true
      [void]$out.Append($c)
      $prevSpace = $false
    } elseif ($c -eq '|') {
      # Vertical-bar strings (|…|) may contain {{templates}} that are not brace-strings
      $inPipe = $true
      [void]$out.Append($c)
      $prevSpace = $false
    } elseif ($c -eq '{') {
      $inBrace = $true
      [void]$out.Append($c)
      $prevSpace = $false
    } elseif ($c -eq "'") {
      # Line comment — copy through EOL so quotes/braces inside do not hijack the scanner
      [void]$out.Append($c)
      while (($i + 1) -lt $Body.Length) {
        $i++
        $c2 = $Body[$i]
        [void]$out.Append($c2)
        if ($c2 -eq "`n" -or $c2 -eq "`r") { break }
      }
      $prevSpace = $true
    } elseif ($c -eq ':' -and $prevSpace -and ($i + 1) -lt $Body.Length -and [char]::IsWhiteSpace($Body[$i + 1])) {
      # stmt : stmt ↔ newline — drop colon; whitespace collapse handles the rest
      continue
    } elseif ([char]::IsWhiteSpace($c)) {
      if (-not $prevSpace) {
        [void]$out.Append(' ')
        $prevSpace = $true
      }
    } else {
      [void]$out.Append([char]::ToLowerInvariant($c))
      $prevSpace = $false
    }
  }
  # Domino drops trailing colon on GoTo/GoSub, Select Case expr, and Case labels
  $folded = [regex]::Replace($out.ToString().Trim(), '(?i)\b(goto|gosub)(\s+)(\w+):', '$1$2$3')
  $folded = [regex]::Replace($folded, '(?i)\b(select\s+case\s+)([^:\n]+?):(\s)', '$1$2$3')
  return [regex]::Replace($folded, '(?i)\b(case\s+)([^:\n]+?):(\s)', '$1$2$3')
}

function Invoke-StripHideV3V4Tokens([string]$Text) {
  return [regex]::Replace($Text, "(?i)\s+hide=(['""])([^'""]*)\1", {
    param($m)
    $q = $m.Groups[1].Value
    $onAgent = $false
    $lt = $Text.LastIndexOf('<', $m.Index)
    if ($lt -ge 0) {
      $gt = $Text.IndexOf('>', $lt)
      if ($gt -gt $m.Index) {
        $open = $Text.Substring($lt + 1, $gt - $lt - 1).Trim()
        if ($open.Length -gt 0 -and $open[0] -ne '/') {
          $name = ($open -split '[\s/]', 2)[0]
          if ($name -and $name.Equals('agent', [StringComparison]::OrdinalIgnoreCase)) { $onAgent = $true }
        }
      }
    }
    $kept = @()
    foreach ($tok in ($m.Groups[2].Value -split '\s+')) {
      if (-not $tok) { continue }
      $lower = $tok.ToLowerInvariant()
      if ($lower -eq 'v3' -or $lower -eq 'v4' -or $lower -eq 'v4strict') { continue }
      if ($onAgent -and $lower -eq 'mobile') { continue }
      $kept += $tok
    }
    if ($kept.Count -eq 0) { return '' }
    return (" hide={0}{1}{0}" -f $q, ($kept -join ' '))
  })
}

function Invoke-CollapseEmptyPardefs([string]$Text) {
  $emptyIds = New-Object 'System.Collections.Generic.HashSet[string]'
  foreach ($m in [regex]::Matches($Text, "(?i)<pardef\s+id=(['""])([^'""]+)\1\s*/>")) {
    [void]$emptyIds.Add($m.Groups[2].Value)
  }
  foreach ($m in [regex]::Matches($Text, "(?i)<pardef\s+id=(['""])([^'""]+)\1\s*>\s*</pardef>")) {
    [void]$emptyIds.Add($m.Groups[2].Value)
  }
  $s = $Text
  foreach ($id in @($emptyIds)) {
    $esc = [regex]::Escape($id)
    $s = [regex]::Replace($s, "(?i)<pardef\s+id=(['""])$esc\1\s*/>", '')
    $s = [regex]::Replace($s, "(?i)<pardef\s+id=(['""])$esc\1\s*>\s*</pardef>", '')
    $s = [regex]::Replace($s, "(?i)(<par)\s+def=(['""])$esc\2", '$1')
  }
  return $s
}

function Invoke-StripRedundantAliasEqName([string]$Text) {
  $re = [regex]'(?is)<([a-z0-9]+)\b([^>]*?)>'
  $sb = New-Object System.Text.StringBuilder ($Text.Length)
  $pos = 0
  foreach ($m in $re.Matches($Text)) {
    if ($m.Index -gt $pos) { [void]$sb.Append($Text.Substring($pos, $m.Index - $pos)) }
    $tag = $m.Groups[1].Value
    $attrs = $m.Groups[2].Value
    $am = [regex]::Match($attrs, "(?i)\balias=(['""])([^'""]*)\1")
    $nm = [regex]::Match($attrs, "(?i)\bname=(['""])([^'""]*)\1")
    if ($am.Success -and $nm.Success) {
      $q = $am.Groups[1].Value
      $name = $nm.Groups[2].Value.Trim()
      $tokens = @($am.Groups[2].Value.Split('|') | ForEach-Object { $_.Trim() } | Where-Object {
          $_ -ne '' -and $_.ToLowerInvariant() -ne $name.ToLowerInvariant()
        })
      if ($tokens.Count -eq 0) {
        $attrs = [regex]::Replace($attrs, "(?i)\s+alias=(['""])[^'""]*\1", '')
      } else {
        $joined = [string]::Join('|', $tokens)
        $attrs = [regex]::Replace(
          $attrs,
          "(?i)\balias=(['""])[^'""]*\1",
          ("alias={0}{1}{0}" -f $q, $joined))
      }
      [void]$sb.Append(('<' + $tag + $attrs + '>'))
      $pos = $m.Index + $m.Length
      continue
    }
    [void]$sb.Append($m.Value)
    $pos = $m.Index + $m.Length
  }
  if ($pos -lt $Text.Length) { [void]$sb.Append($Text.Substring($pos)) }
  return $sb.ToString()
}

function Invoke-TrimNameAliasValues([string]$Text) {
  $re = [regex]"(?i)\b(name|alias)=(['""])\s*(.*?)\s*\2"
  $sb = New-Object System.Text.StringBuilder ($Text.Length)
  $pos = 0
  foreach ($m in $re.Matches($Text)) {
    if ($m.Index -gt $pos) { [void]$sb.Append($Text.Substring($pos, $m.Index - $pos)) }
    [void]$sb.Append(('{0}={1}{2}{1}' -f $m.Groups[1].Value, $m.Groups[2].Value, $m.Groups[3].Value.Trim()))
    $pos = $m.Index + $m.Length
  }
  if ($pos -lt $Text.Length) { [void]$sb.Append($Text.Substring($pos)) }
  return $sb.ToString()
}

function Invoke-SortAclEntries([string]$Text) {
  if ([string]::IsNullOrWhiteSpace($Text) -or $Text -notmatch '(?i)<acl\b') { return $Text }
  $aclMatch = [regex]::Match($Text, '(?is)<acl\b[^>]*>.*?</acl>')
  if (-not $aclMatch.Success) { return $Text }
  $acl = $aclMatch.Value
  $entryRe = [regex]'(?is)<aclentry\b[^>]*/>|<aclentry\b[^>]*>.*?</aclentry>'
  $entries = @($entryRe.Matches($acl))
  if ($entries.Count -lt 2) { return $Text }
  $sorted = $entries | Sort-Object {
    $nm = [regex]::Match($_.Value, "(?i)\bname=(['""])(.*?)\1")
    if ($nm.Success) { $nm.Groups[2].Value.ToLowerInvariant() } else { '' }
  }
  $first = $entries[0].Index
  $last = $entries[$entries.Count - 1]
  $end = $last.Index + $last.Length
  $before = $acl.Substring(0, $first)
  $after = $acl.Substring($end)
  $joined = ($sorted | ForEach-Object { $_.Value }) -join ''
  $newAcl = $before + $joined + $after
  return $Text.Substring(0, $aclMatch.Index) + $newAcl + $Text.Substring($aclMatch.Index + $aclMatch.Length)
}

function Invoke-SortTagAttributes([string]$Tag) {
  if ($Tag.StartsWith('</') -or $Tag.StartsWith('<?') -or $Tag.StartsWith('<!')) { return $Tag }
  $m = [regex]::Match($Tag, '^<([^\s/>]+)(\s+.*?)?(/?)>$')
  if (-not $m.Success) { return $Tag }
  $name = $m.Groups[1].Value
  $attrBlob = $m.Groups[2].Value
  $slash = $m.Groups[3].Value
  if ([string]::IsNullOrWhiteSpace($attrBlob)) { return $Tag }
  $attrs = New-Object System.Collections.Generic.List[string]
  foreach ($am in [regex]::Matches($attrBlob, "([\w:.-]+)\s*=\s*(['""])(.*?)\2")) {
    [void]$attrs.Add(("{0}={1}{2}{1}" -f $am.Groups[1].Value, $am.Groups[2].Value, $am.Groups[3].Value))
  }
  if ($attrs.Count -lt 2) { return $Tag }
  $sorted = ($attrs | Sort-Object)
  return ('<' + $name + ' ' + ($sorted -join ' ') + $slash + '>')
}

function Invoke-RemapAttrValues([string]$Text, [string]$Pattern, $IdMap) {
  $re = [regex]$Pattern
  $sb = New-Object System.Text.StringBuilder ($Text.Length)
  $pos = 0
  foreach ($m in $re.Matches($Text)) {
    if ($m.Index -gt $pos) { [void]$sb.Append($Text.Substring($pos, $m.Index - $pos)) }
    $raw = $m.Groups[3].Value
    $mapped = if ($IdMap.ContainsKey($raw)) { $IdMap[$raw] } else { $raw }
    [void]$sb.Append($m.Groups[1].Value)
    [void]$sb.Append($m.Groups[2].Value)
    [void]$sb.Append($mapped)
    [void]$sb.Append($m.Groups[2].Value)
    $pos = $m.Index + $m.Length
  }
  if ($pos -lt $Text.Length) { [void]$sb.Append($Text.Substring($pos)) }
  return $sb.ToString()
}
