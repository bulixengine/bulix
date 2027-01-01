# Real-window consumer check driver (BX-367F / BX-365I). Windows only.
# Starts "java @ArgFile" (example.consumer.WindowCheck), waits for the first frame, finds the process's
# top-level window titled "Bulix", posts a mouse click to the middle of its client area, waits for the
# click and the redrawn frame, then posts WM_CLOSE and expects the process to exit with 0 after
# printing WINDOW-CLOSED. Messages go to the window only (PostMessage); the screen is not touched.
param(
    [Parameter(Mandatory = $true)][string]$Java,
    [Parameter(Mandatory = $true)][string]$ArgFile,
    [Parameter(Mandatory = $true)][string]$Log,
    [int]$TimeoutSec = 60
)
$ErrorActionPreference = 'Stop'

Add-Type -TypeDefinition @"
using System;
using System.Runtime.InteropServices;
using System.Text;
public static class BulixWin {
    public delegate bool EnumProc(IntPtr hWnd, IntPtr lParam);
    [DllImport("user32.dll")] public static extern bool EnumWindows(EnumProc cb, IntPtr lParam);
    [DllImport("user32.dll")] public static extern uint GetWindowThreadProcessId(IntPtr hWnd, out uint pid);
    [DllImport("user32.dll")] public static extern bool IsWindowVisible(IntPtr hWnd);
    [DllImport("user32.dll", CharSet = CharSet.Unicode)] public static extern int GetWindowText(IntPtr hWnd, StringBuilder s, int n);
    [DllImport("user32.dll")] public static extern bool GetClientRect(IntPtr hWnd, out RECT r);
    [DllImport("user32.dll")] public static extern bool PostMessage(IntPtr hWnd, uint msg, IntPtr w, IntPtr l);
    [StructLayout(LayoutKind.Sequential)] public struct RECT { public int Left, Top, Right, Bottom; }
    public static IntPtr Find(uint pid, string title) {
        IntPtr found = IntPtr.Zero;
        EnumWindows((h, l) => {
            uint p; GetWindowThreadProcessId(h, out p);
            if (p != pid || !IsWindowVisible(h)) return true;
            var sb = new StringBuilder(256); GetWindowText(h, sb, 256);
            if (sb.ToString() == title) { found = h; return false; }
            return true;
        }, IntPtr.Zero);
        return found;
    }
}
"@

$out = "$Log.out"
$err = "$Log.err"
$proc = Start-Process -FilePath $Java -ArgumentList "@$ArgFile" -NoNewWindow -PassThru -RedirectStandardOutput $out -RedirectStandardError $err
$null = $proc.Handle  # keep the handle so ExitCode is available after exit

# The java process keeps its redirected output open for writing, so open it with ReadWrite sharing
# (File.ReadAllText refuses a file another process is writing and would end the driver, leaving the window open).
function Read-Shared([string]$path) {
    if (-not (Test-Path $path)) { return '' }
    $fs = [IO.File]::Open($path, [IO.FileMode]::Open, [IO.FileAccess]::Read, [IO.FileShare]::ReadWrite -bor [IO.FileShare]::Delete)
    try { return (New-Object IO.StreamReader($fs)).ReadToEnd() } finally { $fs.Dispose() }
}

function Read-Log { return Read-Shared $out }

function Wait-Marker([string]$marker) {
    $deadline = (Get-Date).AddSeconds($TimeoutSec)
    while ((Get-Date) -lt $deadline) {
        if ((Read-Log).Contains($marker)) { return $true }
        if ($proc.HasExited) { return (Read-Log).Contains($marker) }
        Start-Sleep -Milliseconds 100
    }
    return $false
}

function Stop-Run([string]$why) {
    if (-not $proc.HasExited) { Stop-Process -Id $proc.Id -Force }
    $text = (Read-Log) + "`n" + (Read-Shared $err)
    [IO.File]::WriteAllText($Log, $text + "`nDRIVER FAIL: $why`n")
    Write-Output $text
    Write-Output "DRIVER FAIL: $why"
    exit 1
}

# Whatever ends the driver (a failed check or an error in this script), never leave the window behind.
try {
    if (-not (Wait-Marker 'WINDOW-FIRST-FRAME')) { Stop-Run 'no first frame' }
    $hwnd = [IntPtr]::Zero
    $deadline = (Get-Date).AddSeconds($TimeoutSec)
    while ($hwnd -eq [IntPtr]::Zero -and (Get-Date) -lt $deadline) {
        $hwnd = [BulixWin]::Find([uint32]$proc.Id, 'Bulix')
        if ($hwnd -eq [IntPtr]::Zero) { Start-Sleep -Milliseconds 100 }
    }
    if ($hwnd -eq [IntPtr]::Zero) { Stop-Run 'window titled Bulix not found' }

    $r = New-Object BulixWin+RECT
    [void][BulixWin]::GetClientRect($hwnd, [ref]$r)
    $x = [int](($r.Right - $r.Left) / 2)
    $y = [int](($r.Bottom - $r.Top) / 2)
    $lp = [IntPtr](($y -shl 16) -bor ($x -band 0xFFFF))
    # WM_MOUSEMOVE, WM_LBUTTONDOWN (MK_LBUTTON), WM_LBUTTONUP, posted back to back. The window calls
    # TrackMouseEvent on the move; the real cursor is outside the window (the driver never moves it), so
    # Windows queues WM_MOUSELEAVE, which resets the pointer. A gap before the press, or a leave that is
    # delivered first, loses the press, so the same click is posted again (up to 5 times, logged).
    $attempts = 0
    $clicked = $false
    while (-not $clicked -and $attempts -lt 5) {
        $attempts++
        [void][BulixWin]::PostMessage($hwnd, 0x0200, [IntPtr]0, $lp)
        [void][BulixWin]::PostMessage($hwnd, 0x0201, [IntPtr]1, $lp)
        [void][BulixWin]::PostMessage($hwnd, 0x0202, [IntPtr]0, $lp)
        $deadline = (Get-Date).AddSeconds(3)
        while (-not $clicked -and (Get-Date) -lt $deadline -and -not $proc.HasExited) {
            $clicked = (Read-Log).Contains('WINDOW-CLICKED')
            if (-not $clicked) { Start-Sleep -Milliseconds 100 }
        }
    }
    Write-Output "DRIVER click attempts: $attempts"
    if (-not $clicked) { Stop-Run "click was not delivered ($attempts attempts)" }
    if (-not (Wait-Marker 'WINDOW-UPDATED-FRAME')) { Stop-Run 'no frame after the click' }

    # WM_CLOSE
    [void][BulixWin]::PostMessage($hwnd, 0x0010, [IntPtr]0, [IntPtr]0)
    if (-not $proc.WaitForExit($TimeoutSec * 1000)) { Stop-Run 'process did not exit after WM_CLOSE' }
    $proc.WaitForExit()
    $text = Read-Log
    [IO.File]::WriteAllText($Log, $text)
    Write-Output $text
    if ($proc.ExitCode -ne 0) { Write-Output "DRIVER FAIL: exit code $($proc.ExitCode)"; exit 1 }
    if (-not $text.Contains('WINDOW-CLOSED')) { Write-Output 'DRIVER FAIL: no WINDOW-CLOSED'; exit 1 }
    Write-Output "DRIVER OK (client center ${x},${y} clicked after $attempts attempt(s), closed)"
    exit 0
} finally {
    if (-not $proc.HasExited) { Stop-Process -Id $proc.Id -Force -ErrorAction SilentlyContinue }
}
