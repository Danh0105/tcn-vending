param(
    [string]$Serial = '192.168.1.59:5555',
    [string]$AdbPath = "$env:LOCALAPPDATA\Temp\codex-inbox310-platform-tools\platform-tools\adb.exe"
)
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Windows.Forms
Add-Type -AssemblyName System.Drawing
if (!(Test-Path -LiteralPath $AdbPath)) { throw "ADB not found: $AdbPath" }
$state = & $AdbPath -s $Serial get-state 2>$null
if ($LASTEXITCODE -ne 0 -or "$state".Trim() -ne 'device') {
    throw "INBOX310 is not connected. Run: adb connect $Serial"
}

# Only this focused window receives keys. No global keyboard hook or key log.
$queue = New-Object 'System.Collections.Generic.Queue[string]'
$script:pending = $null
$form = New-Object System.Windows.Forms.Form
$form.Text = "INBOX310 - PC keyboard - $Serial"
$form.Size = New-Object System.Drawing.Size(660, 340)
$form.StartPosition = 'CenterScreen'
$form.KeyPreview = $true
$form.Font = New-Object System.Drawing.Font('Segoe UI', 11)
$help = New-Object System.Windows.Forms.Label
$help.Location = New-Object System.Drawing.Point(20, 20)
$help.Size = New-Object System.Drawing.Size(610, 160)
$help.Text = "Click this window, then type to control INBOX310.`r`n`r`nLetters (without accents), numbers, space, @ . _ : / -`r`nEnter / Backspace / Delete / Tab / Arrow keys`r`nEsc = Android Back     F2 = Android Home`r`n`r`nClick another PC window to stop forwarding. Close to disconnect."
$status = New-Object System.Windows.Forms.Label
$status.Location = New-Object System.Drawing.Point(20, 205)
$status.Size = New-Object System.Drawing.Size(610, 65)
$status.Text = 'Ready. Tap a text field on INBOX310 before typing.'
$form.Controls.AddRange(@($help, $status))

function Queue-Key([string]$Command) {
    if ($queue.Count -ge 128) {
        $status.Text = 'Queue full. Wait for the device before typing more.'
        return
    }
    $queue.Enqueue($Command)
}
$form.add_KeyDown({
    param($sender, $event)
    if ($event.Alt -or $event.Control) { return }
    $code = switch ($event.KeyCode.ToString()) {
        'Enter' {66}; 'Back' {67}; 'Delete' {112}; 'Tab' {61}
        'Left' {21}; 'Right' {22}; 'Up' {19}; 'Down' {20}
        'Escape' {4}; 'F2' {3}
    }
    if ($null -ne $code) {
        Queue-Key "keyevent $code"
        $event.SuppressKeyPress = $true
        $event.Handled = $true
    }
})
$form.add_KeyPress({
    param($sender, $event)
    $char = [string]$event.KeyChar
    if ($char -eq ' ') {
        Queue-Key 'keyevent 62'
    } elseif ($char -cmatch '^[a-zA-Z0-9@._:/-]$') {
        # Strict allowlist: never forward shell metacharacters to adb shell.
        Queue-Key "text $char"
    } elseif (![char]::IsControl($event.KeyChar)) {
        $status.Text = 'Unsupported character. Use English keyboard / unaccented text.'
    }
    $event.Handled = $true
})
$timer = New-Object System.Windows.Forms.Timer
$timer.Interval = 25
$timer.add_Tick({
    if ($null -ne $script:pending) {
        if (!$script:pending.HasExited) {
            if (((Get-Date) - $script:startedAt).TotalSeconds -gt 5) {
                $script:pending.Kill()
                $queue.Clear()
                $status.Text = 'Device timeout. Pending keys discarded.'
            }
            return
        }
        if ($script:pending.ExitCode -ne 0) {
            $queue.Clear()
            $status.Text = 'ADB failed. Check the device connection.'
        }
        $script:pending.Dispose()
        $script:pending = $null
    }
    if ($queue.Count -eq 0) { return }
    $command = $queue.Dequeue()
    $info = New-Object System.Diagnostics.ProcessStartInfo
    $info.FileName = $AdbPath
    $info.Arguments = "-s $Serial shell input $command"
    $info.UseShellExecute = $false
    $info.CreateNoWindow = $true
    $info.RedirectStandardOutput = $true
    $info.RedirectStandardError = $true
    try {
        $script:pending = [System.Diagnostics.Process]::Start($info)
        $script:startedAt = Get-Date
        $status.Text = "Forwarding to INBOX310. Pending keys: $($queue.Count)"
    } catch {
        $queue.Clear()
        $status.Text = 'Could not start ADB. Close and reopen this window.'
    }
})
$form.add_Deactivate({ $queue.Clear(); $status.Text = 'Paused. Click this window to resume.' })
$form.add_Activated({ $status.Text = 'Ready. Keyboard forwards only while this window is active.' })
$form.add_FormClosed({
    $timer.Stop()
    $queue.Clear()
    if ($null -ne $script:pending) {
        if (!$script:pending.HasExited) { $script:pending.Kill() }
        $script:pending.Dispose()
    }
    $timer.Dispose()
})
$timer.Start()
[System.Windows.Forms.Application]::Run($form)
$form.Dispose()
