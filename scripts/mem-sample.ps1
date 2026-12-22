param(
    [Parameter(Mandatory = $true)]
    [string]$Serial,
    [int]$DurationMinutes = 30,
    [int]$IntervalSeconds = 30,
    [string]$OutputCsv = ""
)

$ErrorActionPreference = "Stop"
if (-not $OutputCsv) {
    $Root = Split-Path -Parent $PSScriptRoot
    $OutputCsv = Join-Path $Root ("baseline\memory-{0}.csv" -f (Get-Date -Format "yyyyMMdd-HHmmss"))
}
$Directory = Split-Path -Parent $OutputCsv
if ($Directory) { New-Item -ItemType Directory -Force -Path $Directory | Out-Null }

function Invoke-Adb([string[]]$Arguments) {
    $Output = & adb -s $Serial @Arguments 2>&1
    if ($LASTEXITCODE -ne 0) { return $null }
    return ($Output -join "`n")
}

$End = (Get-Date).AddMinutes($DurationMinutes)
$Rows = [System.Collections.Generic.List[object]]::new()
"timestamp,pid,running,rss_kb,hwm_kb,pss_kb,anonymous_kb,threads" | Set-Content -LiteralPath $OutputCsv -Encoding utf8
Write-Host "Sampling $Serial for $DurationMinutes minute(s) every $IntervalSeconds second(s) -> $OutputCsv"

while ((Get-Date) -lt $End) {
    $Now = (Get-Date).ToString("yyyy-MM-ddTHH:mm:ssK")
    $PidText = Invoke-Adb @("shell", "cat /data/adb/hyperos-fcm-fix/daemon.pid 2>/dev/null")
    $DaemonPid = if ($PidText) { $PidText.Trim() } else { "" }
    $Row = [ordered]@{ timestamp = $Now; pid = $DaemonPid; running = "false"; rss_kb = ""; hwm_kb = ""; pss_kb = ""; anonymous_kb = ""; threads = "" }
    if ($DaemonPid -match '^\d+$') {
        $Info = Invoke-Adb @("shell", "test -d /proc/$DaemonPid && { grep -E '^(VmRSS|VmHWM|Threads):' /proc/$DaemonPid/status; grep -E '^(Pss|Rss|Anonymous):' /proc/$DaemonPid/smaps_rollup; }")
        if ($Info) {
            $Row.running = "true"
            foreach ($Line in ($Info -split "`n")) {
                if ($Line -match '^VmRSS:\s+(\d+)') { $Row.rss_kb = $Matches[1] }
                if ($Line -match '^VmHWM:\s+(\d+)') { $Row.hwm_kb = $Matches[1] }
                if ($Line -match '^Threads:\s+(\d+)') { $Row.threads = $Matches[1] }
                if ($Line -match '^Pss:\s+(\d+)') { $Row.pss_kb = $Matches[1] }
                if ($Line -match '^Anonymous:\s+(\d+)') { $Row.anonymous_kb = $Matches[1] }
            }
        }
    }
    $Line = ($Row.GetEnumerator() | ForEach-Object { $_.Value }) -join ","
    Add-Content -LiteralPath $OutputCsv -Value $Line -Encoding utf8
    $Rows.Add([pscustomobject]$Row)
    Write-Host $Line
    $Remaining = ($End - (Get-Date)).TotalSeconds
    if ($Remaining -le 0) { break }
    Start-Sleep -Seconds ([Math]::Min($IntervalSeconds, [Math]::Max(1, [int]$Remaining)))
}

$Valid = @($Rows | Where-Object { $_.running -eq "true" -and $_.pss_kb -ne "" })
if ($Valid.Count -gt 0) {
    $Pss = $Valid | ForEach-Object { [int]$_.pss_kb }
    $Rss = $Valid | ForEach-Object { [int]$_.rss_kb }
    $Hwm = $Valid | ForEach-Object { [int]$_.hwm_kb }
    Write-Host ("Samples={0} running={1} PSS avg={2:N1} KiB max={3:N1} KiB, RSS avg={4:N1} KiB max={5:N1} KiB, HWM max={6:N1} KiB" -f $Rows.Count, $Valid.Count, ($Pss | Measure-Object -Average).Average, ($Pss | Measure-Object -Maximum).Maximum, ($Rss | Measure-Object -Average).Average, ($Rss | Measure-Object -Maximum).Maximum, ($Hwm | Measure-Object -Maximum).Maximum)
}
