# Shared DXL normalizer for CompareMode=full / DesignDiff parity.
# Dot-source from smoke-dxl-roundtrip.ps1 and triage scripts.
# Keep in sync with DesignDiff.normalizeForDiff (Java).

function Normalize-Dxl([string]$Dxl) {
  if ([string]::IsNullOrWhiteSpace($Dxl)) { return "" }
  $s = $Dxl
  $s = [regex]::Replace($s, '<\?xml[^?]*\?>', '', 'IgnoreCase')
  # Volatile / identity attrs that legitimately change across NSF copies
  foreach ($attr in @(
      'replicaid', 'noteid', 'unid', 'sequence', 'updatedby', 'wassignedby',
      'lastmodified', 'lastaccessed', 'created', 'modified', 'revision',
      'designerversion', 'fromtemplate', 'templatemodifiedtime', 'database',
      # Domino often drops these on DXL import
      'adminserver', 'noquery',
      # Rich-text composite counters regenerated on import
      'prevtype', 'nexttype', 'afterparcount', 'aftercontainercount', 'afterbegincount',
      # Common default-ish attrs Domino drops/adds on rewrite
      'rightmargin', 'repeat', 'controlbgcolor', 'headerbgcolor', 'marginbgcolor'
    )) {
    $s = [regex]::Replace($s, "\s+$attr\s*=\s*(['""])[^'""]*\1", '', 'IgnoreCase')
  }
  # Domino rewrite noise on every import/sign
  foreach ($tag in @(
      'noteinfo', 'revisions', 'updatedby', 'wassignedby', 'revision', 'creation', 'modified',
      'lastmodified', 'lastaccessed', 'logentry', 'designchange', 'rundata', 'agentmodified'
    )) {
    $s = [regex]::Replace($s, "(?is)<$tag\b[^>]*>.*?</$tag>", '', 'IgnoreCase')
    $s = [regex]::Replace($s, "(?is)<$tag\b[^>]*/\s*>", '', 'IgnoreCase')
  }
  foreach ($item in @(
      '\$DesignerBuild', '\$\$ScriptName', '\$UpdatedBy', '\$Revisions',
      '\$DesignerVersion', '\$TemplateServerName'
    )) {
    $s = [regex]::Replace($s, "(?is)<item\s+name=(['""])$item\1[^>]*>.*?</item>", '', 'IgnoreCase')
    $s = [regex]::Replace($s, "(?is)<item\s+name=(['""])$item\1[^>]*/\s*>", '', 'IgnoreCase')
  }
  # Whitespace inside tags + stable attribute order (Domino reorders attrs)
  $sb = New-Object System.Text.StringBuilder ($s.Length)
  $pos = 0
  foreach ($m in [regex]::Matches($s, '<[^<>]+>')) {
    if ($m.Index -gt $pos) { [void]$sb.Append($s.Substring($pos, $m.Index - $pos)) }
    $tag = (($m.Value -replace '[\t\r\n]+', ' ') -replace ' {2,}', ' ')
    $tag = [regex]::Replace($tag, '\s+>', '>')
    $tag = Invoke-SortTagAttributes $tag
    [void]$sb.Append($tag)
    $pos = $m.Index + $m.Length
  }
  if ($pos -lt $s.Length) { [void]$sb.Append($s.Substring($pos)) }
  $s = $sb.ToString()
  $s = [regex]::Replace($s, '>\s+<', '><')
  $s = [regex]::Replace($s, '\s+(</)', '$1')
  # Binary payload wrapping often differs only by newlines — strip all WS inside those tags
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
  # Remap pardef/par ids to first-seen order (Domino renumbers on import)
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
  }
  # Default font size Domino injects on action bars; empty backgrounds often dropped
  $s = [regex]::Replace($s, "(?i)(<font\b[^>]*?)\s+size=(['""])9pt\2", '$1')
  $s = [regex]::Replace($s, "(?is)<font\s*/>", '')
  $s = [regex]::Replace($s, "(?is)<background\b[^>]*/\s*>", '')
  $s = [regex]::Replace($s, "(?is)<cellbackground\b[^>]*/\s*>", '')
  $s = [regex]::Replace($s, "(?is)<cellbackground\b[^>]*>\s*</cellbackground>", '')
  # Outline entries: Domino infers type= when missing on export
  $s = [regex]::Replace($s, "(?i)(<outlineentry\b[^>]*?)\s+type=(['""])[^'""]*\2", '$1')
  # Formula REM comments often stripped on import
  $s = [regex]::Replace($s, '(?is)(?<=<formula>)(?:\s*REM\b[^\n]*\n?)+', '')
  # Empty self-closing frameset vs open+close with only whitespace
  $s = [regex]::Replace($s, '(?is)<frameset(\b[^>]*)>\s*</frameset>', '<frameset$1/>')
  # Domino color alias rewrite (gray ↔ #80807f)
  $s = [regex]::Replace($s, "color=(['""])(?:gray|#80807[fF])\1", 'color=$1gray$1')
  # Auto column itemname=$0 / $1 … injected on import (single-quoted so $ is literal)
  $s = [regex]::Replace($s, '\s+itemname=([''"])\$\d+\1', '')
  # Empty $FormulaTV item Domino adds on folders/views
  $s = [regex]::Replace(
    $s,
    '(?is)<item\s+name=([''"])\$FormulaTV\1[^>]*(?:/>|>\s*(?:<text\s*/>|<text>\s*</text>)?\s*</item>)',
    ''
  )
  # Domino drops versioned alias prefixes: alias='1.0|Foo' → alias='Foo'
  $s = [regex]::Replace($s, "alias=(['""])(?:\d+\.\d+\|)+", 'alias=$1')
  # Default field kind Domino injects on import
  $s = [regex]::Replace($s, "\s+kind=(['""])editable\1", '')
  # datetimeformat expanded locale attrs Domino adds
  foreach ($attr in @(
      'dateformat', 'dateseparator1', 'dateseparator2', 'dateseparator3',
      'timeseparator', 'fourdigityearfor21stcentury', 'calendar',
      'dayformat', 'monthformat', 'yearformat', 'weekdayformat', 'preference'
    )) {
    $s = [regex]::Replace($s, "\s+$attr\s*=\s*(['""])[^'""]*\1", '', 'IgnoreCase')
  }
  # Opaque binary payloads Domino rewrites on import — keep the tag, drop payload
  foreach ($tag in @('compositedata', 'rawitemdata')) {
    $s = [regex]::Replace($s, "(?is)<$tag\b[^>]*>.*?</$tag>", "<$tag/>")
    $s = [regex]::Replace($s, "(?is)<$tag\b[^>]*/\s*>", "<$tag/>")
  }
  $s = $s.Trim()
  return $s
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
