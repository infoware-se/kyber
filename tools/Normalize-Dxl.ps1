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

function Normalize-Dxl([string]$Dxl) {
  if ([string]::IsNullOrWhiteSpace($Dxl)) { return "" }
  $s = $Dxl
  $s = [regex]::Replace($s, '<\?xml[^?]*\?>', '', 'IgnoreCase')
  $s = [regex]::Replace($s, '<!DOCTYPE[^>]*>', '', 'IgnoreCase')

  # Volatile / identity attrs (Swiper root attrs + CompareDBs UNID/signer noise)
  foreach ($attr in @(
      'replicaid', 'noteid', 'unid', 'sequence', 'updatedby', 'wassignedby',
      'lastmodified', 'lastaccessed', 'created', 'modified', 'revision',
      'designerversion', 'fromtemplate', 'templatemodifiedtime', 'database',
      'adminserver', 'noquery', 'path', 'formatnoteid', 'codepath',
      # Schema stamps; item flags CompareDBs hides
      'maintenanceversion', 'version', 'sign', 'summary',
      # Rich-text composite counters regenerated on import
      'prevtype', 'nexttype', 'afterparcount', 'aftercontainercount', 'afterbegincount',
      'rightmargin', 'repeat', 'controlbgcolor', 'headerbgcolor', 'marginbgcolor',
      # Databaseinfo host noise (when whole NSF DXL is compared)
      'dbid', 'percentused', 'numberofdocuments', 'diskspace', 'odsversion'
    )) {
    $s = [regex]::Replace($s, "\s+$attr\s*=\s*(['""])[^'""]*\1", '', 'IgnoreCase')
  }
  # Domino injects table leftmargin='0' when source omitted it
  $s = [regex]::Replace($s, "\s+leftmargin=(['""])0(?:\.0+)?(?:in|px)?\1", '', 'IgnoreCase')
  # Domino injects default false/zero view(folder) chrome attrs when source omitted them
  foreach ($attr in @(
      'allowcustomizations', 'allownewdocuments', 'boldunreadrows',
      'evaluateactions', 'hidemarginborder'
    )) {
    $s = [regex]::Replace($s, "\s+$attr=(['""])false\1", '', 'IgnoreCase')
  }
  $s = [regex]::Replace($s, "\s+marginwidth=(['""])0(?:\.0+)?(?:px|in)?\1", '', 'IgnoreCase')
  # Domino injects bgcolor='system' on empty <actionbuttonstyle/>
  $s = [regex]::Replace($s, "(<actionbuttonstyle\b[^>]*?)\s+bgcolor=(['""])system\2", '$1', 'IgnoreCase')
  # Domino injects Notes v3/v4-strict hide on sharedactions roots
  $s = [regex]::Replace($s, "\s+hide=(['""])v3\s+v4strict\1", '', 'IgnoreCase')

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
      '\$FileModDT', '\$EditFilePath'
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
  $sb = New-Object System.Text.StringBuilder ($s.Length)
  $pos = 0
  foreach ($m in [regex]::Matches($s, '<[^<>]+>')) {
    if ($m.Index -gt $pos) { [void]$sb.Append($s.Substring($pos, $m.Index - $pos)) }
    $tag = (($m.Value -replace '[\t\r\n]+', ' ') -replace ' {2,}', ' ')
    $tag = [regex]::Replace($tag, '\s+/>', '/>')
    $tag = [regex]::Replace($tag, '\s+>', '>')
    $tag = Invoke-SortTagAttributes $tag
    [void]$sb.Append($tag)
    $pos = $m.Index + $m.Length
  }
  if ($pos -lt $s.Length) { [void]$sb.Append($s.Substring($pos)) }
  $s = $sb.ToString()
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
  $s = [regex]::Replace($s, "(?is)<font\s*/>", '')
  $s = [regex]::Replace($s, "(?is)<background\b[^>]*/\s*>", '')
  $s = [regex]::Replace($s, "(?is)<cellbackground\b[^>]*/\s*>", '')
  $s = [regex]::Replace($s, "(?is)<cellbackground\b[^>]*>\s*</cellbackground>", '')
  $s = [regex]::Replace($s, "(?i)(<outlineentry\b[^>]*?)\s+type=(['""])[^'""]*\2", '$1')
  # Domino drops REM {DNT Begin/End}; — never use [^\n]* without requiring a newline after
  # whitespace collapse (that would eat the rest of a single-line DXL document).
  $s = [regex]::Replace($s, '(?i)REM\s*\{DNT\s+(?:Begin|End)\}\s*;\s*', '')
  $s = [regex]::Replace($s, '(?is)(?<=<formula>)(?:[ \t]*REM\b[^\n]*\n)+', '')
  $s = [regex]::Replace($s, '(?is)(<formula\b[^>]*>)\s+', '$1')
  $s = [regex]::Replace($s, '(?is)\s+(</formula>)', '$1')
  $s = [regex]::Replace($s, '(?is)<frameset(\b[^>]*)>\s*</frameset>', '<frameset$1/>')
  $s = [regex]::Replace($s, "color=(['""])(?:gray|#80807[fF])\1", 'color=$1gray$1')
  # Domino remaps designer pale-cyan button text #d0fff7 → #e0ffff
  $s = [regex]::Replace($s, "color=(['""])#d0fff7\1", 'color=$1#e0ffff$1', 'IgnoreCase')
  $s = [regex]::Replace($s, '\s+itemname=([''"])\$\d+\1', '')
  $s = [regex]::Replace(
    $s,
    '(?is)<item\s+name=([''"])\$FormulaTV\1[^>]*(?:/>|>\s*(?:<text\s*/>|<text>\s*</text>)?\s*</item>)',
    ''
  )
  $s = [regex]::Replace($s, "alias=(['""])(?:\d+\.\d+\|)+", 'alias=$1')
  $s = [regex]::Replace($s, "\s+kind=(['""])editable\1", '')
  foreach ($attr in @(
      'dateformat', 'dateseparator1', 'dateseparator2', 'dateseparator3',
      'timeseparator', 'fourdigityearfor21stcentury', 'calendar',
      'dayformat', 'monthformat', 'yearformat', 'weekdayformat', 'preference'
    )) {
    $s = [regex]::Replace($s, "\s+$attr\s*=\s*(['""])[^'""]*\1", '', 'IgnoreCase')
  }
  foreach ($tag in @('compositedata', 'rawitemdata')) {
    $s = [regex]::Replace($s, "(?is)<$tag\b[^>]*>.*?</$tag>", "<$tag/>")
    $s = [regex]::Replace($s, "(?is)<$tag\b[^>]*/\s*>", "<$tag/>")
  }
  # Domino may inject an extra empty <compositedata/> after import
  $s = [regex]::Replace($s, '(?i)(?:<compositedata\s*/>){2,}', '<compositedata/>')

  # Empty paragraph / run shells Domino drops or injects
  $s = [regex]::Replace($s, '(?is)<par\b[^>]*/\s*>', '')
  $s = [regex]::Replace($s, '(?is)<par\b[^>]*>\s*(?:<run\b[^>]*>\s*</run>)?\s*</par>', '')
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

  # Soft-identity RT rewrites aliases (AliasCollisionFix / HideVariantFix) — drop for identity
  $s = [regex]::Replace($s, "\s+alias=(['""])[^'""]*\1", '')
  $s = Invoke-TrimNameAliasValues $s
  $s = ($s -replace "`r`n", "`n") -replace "`r", "`n"
  return $s.Trim()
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
