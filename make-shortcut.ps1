param(
    [switch]$Remove
)

# One-time helper: creates desktop shortcuts for Honda VFR800F RC79 Diagnostic Tool.
#   make-shortcut.ps1          -> normal + simulator shortcuts
#   make-shortcut.ps1 -Remove  -> removes them

$dst = $PSScriptRoot   # works from any folder the project is copied to
$pythonw = "$dst\.venv\Scripts\pythonw.exe"
$icon = "$dst\src\honda_vfr800f_diagnostic\ui\hvfr.ico"
$desktop = [Environment]::GetFolderPath("Desktop")

$shell = New-Object -ComObject WScript.Shell

function Make-Shortcut($name, $args_) {
    $lnk = $shell.CreateShortcut("$desktop\$name.lnk")
    $lnk.TargetPath = $pythonw
    $lnk.Arguments = $args_
    $lnk.WorkingDirectory = $dst
    if (Test-Path $icon) { $lnk.IconLocation = $icon }
    $lnk.Description = "Honda VFR800F RC79 Diagnostic Tool"
    $lnk.Save()
    Write-Host "  created: $desktop\$name.lnk"
}

if ($Remove) {
    Remove-Item "$desktop\Honda VFR800F RC79 Diagnostic Tool.lnk" -ErrorAction SilentlyContinue
    Remove-Item "$desktop\Honda VFR800F RC79 Diagnostic Tool (SIM).lnk" -ErrorAction SilentlyContinue
    Write-Host "Shortcuts removed."
    exit 0
}

if (-not (Test-Path $pythonw)) {
    Write-Host "ERROR: $pythonw not found - install the app first (pip install -e .[gui] in C:\HVFR)." -ForegroundColor Red
    exit 1
}

Make-Shortcut "Honda VFR800F RC79 Diagnostic Tool" "-m honda_vfr800f_diagnostic.ui.app"
Make-Shortcut "Honda VFR800F RC79 Diagnostic Tool (SIM)" "-m honda_vfr800f_diagnostic.ui.app --sim"
Write-Host "Done. Double-click the desktop icon to start the app (no console window)."
