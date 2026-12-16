param(
    [switch]$Sim,
    [switch]$Run,
    [switch]$SkipTests
)

# Honda VFR800F RC79 Diagnostic Tool - sync helper
# Syncs code from the mapped backup folder (source of truth) to the local
# run folder, runs the test suite, then optionally launches the GUI.
#
# Usage (PowerShell):
#   powershell -ExecutionPolicy Bypass -File sync.ps1 -Sim     # sync + tests + GUI on virtual ECU
#   powershell -ExecutionPolicy Bypass -File sync.ps1 -Run     # sync + tests + GUI on real hardware
#   powershell -ExecutionPolicy Bypass -File sync.ps1          # sync + tests only

$src = "W:\BACKUP\Honda VFR800F Diagnostic"
$dst = "C:\HVFR"

Write-Host "== Honda VFR800F RC79 Diagnostic Tool: sync (sync.ps1 v3) =="
Write-Host "  $src -> $dst"

robocopy $src $dst /E /XD .venv __pycache__ /NFL /NDL /NJH /NJS /NP | Out-Null
if ($LASTEXITCODE -ge 8) {
    Write-Host "SYNC FAILED (robocopy exit code $LASTEXITCODE)" -ForegroundColor Red
    exit 1
}
Write-Host "  sync OK." -ForegroundColor Green

if (-not $SkipTests) {
    # self-heal: make sure pytest is available in the local venv
    & "$dst\.venv\Scripts\python.exe" -m pytest --version *> $null
    if ($LASTEXITCODE -ne 0) {
        Write-Host "  pytest missing - installing..."
        & "$dst\.venv\Scripts\pip" install --quiet pytest
    }
    Write-Host "== tests =="
    Set-Location $dst   # pytest must run from the project root, not the caller's cwd
    $out = & "$dst\.venv\Scripts\python.exe" -m pytest tests -q --tb=short 2>&1
    $out | Out-File -FilePath "$src\test-log.txt" -Encoding utf8
    $out | Write-Host
    if ($LASTEXITCODE -ne 0) {
        Write-Host "TESTS FAILED - full log: $src\test-log.txt" -ForegroundColor Red
        Write-Host "TESTS FAILED - GUI not started." -ForegroundColor Red
        exit 1
    }
}

# safety: push local ROM backups (precious .bin files) to the server share
$localBackups = "$dst\backups"
if (Test-Path $localBackups) {
    robocopy $localBackups "$src\backups" /E /NFL /NDL /NJH /NJS /NP | Out-Null
    if ($LASTEXITCODE -lt 8) { Write-Host "  ROM backups synced to server share." -ForegroundColor Green }
}

# push table scan results to the server share
$localScans = "$dst\scans"
if (Test-Path $localScans) {
    robocopy $localScans "$src\scans" /E /NFL /NDL /NJH /NJS /NP | Out-Null
    if ($LASTEXITCODE -lt 8) { Write-Host "  table scans synced to server share." -ForegroundColor Green }
}

# push the sessions database (telemetry + DTC events)
$localDb = "$env:LOCALAPPDATA\HVFR\sessions.db"
if (Test-Path $localDb) {
    New-Item -ItemType Directory -Force -Path "$src\data" | Out-Null
    Copy-Item $localDb "$src\data\sessions.db" -Force
    Write-Host "  sessions database synced to server share." -ForegroundColor Green
}

# push automatic frame logs
$localLogs = "$env:LOCALAPPDATA\HVFR"
if (Test-Path $localLogs) {
    robocopy $localLogs "$src\data" frames_*.log /NFL /NDL /NJH /NJS /NP | Out-Null
    if ($LASTEXITCODE -lt 8) { Write-Host "  frame logs synced to server share." -ForegroundColor Green }
}

if ($Sim) {
    Write-Host "== starting GUI (virtual ECU) =="
    & "$dst\.venv\Scripts\hvfr-gui.exe" --sim
}
elseif ($Run) {
    Write-Host "== starting GUI (real hardware) =="
    & "$dst\.venv\Scripts\hvfr-gui.exe"
}
else {
    Write-Host "Done. Start manually: C:\HVFR\.venv\Scripts\hvfr-gui.exe"
}
