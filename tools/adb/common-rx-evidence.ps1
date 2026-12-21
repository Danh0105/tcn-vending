function Get-CommonRxEvidence {
    param([string]$Message, [string]$Timestamp)

    # The first branch is the actual receive dispatcher. The second is its pre-dispatch buffer.
    $origin = $null
    if ($Message -match 'commondAnalyse\(\).*?replyData:\s*(.+)$') {
        $origin = 'dispatch'
    } elseif ($Message -match 'protocolAnalyse\(\) m_read_sbuff:\s*(.+)$') {
        $origin = 'buffer'
    }
    if (-not $origin) { return }
    $text = $Matches[1]
    $pattern = '\$\$\$((?:(?!\$\$\$|%%%)[^\x00-\x1F])*)%%%'
    foreach ($match in [regex]::Matches($text,$pattern)) {
        $body = $match.Groups[1].Value
        $separator = $body.LastIndexOf('|')
        if ($separator -le 1 -or $body -notmatch '^\|(\d{1,2})\|') { continue }
        $code = $Matches[1]
        $payload = $body.Substring(0,$separator + 1)
        $wireChecksum = $body.Substring($separator + 1)
        $expected = 0
        foreach ($character in $payload.ToCharArray()) { $expected += [int]$character }
        $checksum = 'INVALID'
        if ($payload -match '[^\x20-\x7E]') {
            $checksum = 'UNVERIFIED_CHARSET'
        } elseif ($wireChecksum -ceq $expected.ToString([Globalization.CultureInfo]::InvariantCulture)) {
            $checksum = 'VALID'
        }
        $fields = $payload.Substring(1,$payload.Length - 2).Split('|')
        $structure = 'UNREVIEWED_CODE'
        switch ($code) {
            '18' { $structure = if ($fields.Count -ge 2 -and $fields[1]) { 'FIELD_PRESENT' } else { 'MISSING_FIELD' } }
            '25' { $structure = if ($fields.Count -ge 11 -and $fields[2] -match '^\d+$' -and
                    $fields[4] -match '^\d+$' -and $fields[5] -match '^\d+$') { 'SOURCE_SHAPE' } else { 'UNEXPECTED' } }
            '31' { $structure = if ($fields.Count -ge 4 -and $fields[1] -and $fields[2] -and $fields[3]) {
                    'SOURCE_SHAPE' } else { 'UNEXPECTED' } }
            '33' { $structure = if ($fields.Count -ge 3 -and $fields[1] -match '^\d+$' -and
                    $fields[2] -match '^-?\d+$') { 'SOURCE_SHAPE' } else { 'UNEXPECTED' } }
        }
        [pscustomobject]@{
            Timestamp = $Timestamp; Origin = $origin; Code = $code; Checksum = $checksum
            Structure = $structure; PayloadCharacters = $payload.Length; FieldCount = $fields.Count
        }
    }
}
