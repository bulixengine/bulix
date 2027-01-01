# Low-end PC measurement (plan BX-353 "low-end PC" / section 4.6): the Chrome pair benchmark on CPU and GPU drawing, plus the machine record.
# Instructions for the person running it: docs/LOW_END_PC_MEASUREMENT.html.
#
#   powershell -ExecutionPolicy Bypass -File core/src/benchmark/other_engines/lowend-measure.ps1                 # full run (REPS 3, GPU and CPU drawing)
#   powershell -ExecutionPolicy Bypass -File core/src/benchmark/other_engines/lowend-measure.ps1 -Smoke          # 2 scenarios, REPS 3: checks that everything works (~5 min)
#   powershell -ExecutionPolicy Bypass -File core/src/benchmark/other_engines/lowend-measure.ps1 -GpuOnly        # skip the CPU-drawing copies of the GL scenarios
#   powershell -ExecutionPolicy Bypass -File core/src/benchmark/other_engines/lowend-measure.ps1 -Scenarios "showcase/hover/gl showcase/hover/cpu"
#
# What it does: records the machine (CPU, memory, GPU and driver, display, power, OS, versions) to env.txt / env.json, builds the bench
# classpath (gradlew :core:profileClasspath), runs core/src/benchmark/other_engines/run-matrix.sh pair (display check first, then alternating
# :core / Chrome trials; PAIR_CPU=all adds a CPU-drawing copy of every GL scenario), optionally CompareRunMain audit, and zips the
# results (without the classpath snapshot and the exported documents) to <out>.zip. It keeps the PC awake while it runs.
# Do not use the PC while it measures.
#
# NOTE: keep this file ASCII-only (Windows PowerShell 5.1 reads BOM-less UTF-8 as ANSI).
param(
    [string]$Out = "",
    [int]$Reps = 3,
    [switch]$GpuOnly,
    [switch]$Smoke,
    [string]$Scenarios = "",
    [switch]$Audit,
    [string]$Bash = "C:\Program Files\Git\bin\bash.exe"
)
$ErrorActionPreference = "Stop"
$root = (Resolve-Path (Join-Path $PSScriptRoot "..\..\..\..")).Path
Set-Location $root
if ($Out -eq "") { $Out = Join-Path $root ("build\lowend-" + (Get-Date -Format "yyyyMMdd-HHmm")) }
New-Item -ItemType Directory -Force $Out | Out-Null
$Out = (Resolve-Path $Out).Path
$log = Join-Path $Out "lowend.log"
function Write-Step([string]$m) { $line = (Get-Date -Format "HH:mm:ss") + " " + $m; Write-Host $line; Add-Content -Path $log -Value $line -Encoding UTF8 }

# ---- prerequisites ----
$problems = @()
$java = Get-Command java -ErrorAction SilentlyContinue
if ($null -eq $java) { $problems += "java is not on PATH (install a JDK 21 or newer)" }
$node = Get-Command node -ErrorAction SilentlyContinue
if ($null -eq $node) { $problems += "node is not on PATH (install Node.js 22 or newer)" }
if (-not (Test-Path $Bash)) { $problems += "Git Bash not found at $Bash (install Git for Windows or pass -Bash <path to bash.exe>)" }
# Chrome: CHROME_BIN, else the machine-wide install, else the per-user install (%LOCALAPPDATA%). The Chrome side reads CHROME_BIN
$chromeCandidates = @("C:/Program Files/Google/Chrome/Application/chrome.exe", "C:/Program Files (x86)/Google/Chrome/Application/chrome.exe", (Join-Path $env:LOCALAPPDATA "Google/Chrome/Application/chrome.exe"))
$chrome = if ($env:CHROME_BIN) { $env:CHROME_BIN } else { $chromeCandidates | Where-Object { Test-Path $_ } | Select-Object -First 1 }
if (-not $chrome -or -not (Test-Path $chrome)) { $problems += "Chrome not found (looked at CHROME_BIN and $($chromeCandidates -join ", "); install Chrome or set CHROME_BIN)" }
else { $env:CHROME_BIN = $chrome }
if ($null -ne $node) {
    $nv = (& node --version).Trim()
    if ([int]($nv.TrimStart('v').Split('.')[0]) -lt 22) { $problems += "Node.js $nv is too old (22 or newer: the Chrome side uses the built-in WebSocket)" }
}
if ($null -ne $java) {
    $jv = (& cmd /c "java -version 2>&1" | Select-Object -First 1)
    if ($jv -match '"(\d+)') { if ([int]$Matches[1] -lt 21) { $problems += "java is $jv (21 or newer)" } }
}
if ($problems.Count -gt 0) { $problems | ForEach-Object { Write-Host "NG: $_" }; exit 2 }

# ---- the machine record ----
Write-Step "recording the machine to env.txt"
Add-Type -AssemblyName System.Windows.Forms
$cpu = Get-CimInstance Win32_Processor | Select-Object -First 1
$cs = Get-CimInstance Win32_ComputerSystem
$os = Get-CimInstance Win32_OperatingSystem
$mem = @(Get-CimInstance Win32_PhysicalMemory)
$gpus = @(Get-CimInstance Win32_VideoController)
$power = [System.Windows.Forms.SystemInformation]::PowerStatus
$scheme = (& powercfg /getactivescheme | Out-String).Trim()
$dpi = $null
try { $dpi = (Get-ItemProperty "HKCU:\Control Panel\Desktop\WindowMetrics" -Name AppliedDPI -ErrorAction Stop).AppliedDPI } catch { }
$screens = [System.Windows.Forms.Screen]::AllScreens | ForEach-Object { "{0}x{1}{2}" -f $_.Bounds.Width, $_.Bounds.Height, $(if ($_.Primary) { " (primary)" } else { "" }) }
$rev = (& git rev-parse --short HEAD 2>$null)
$dirty = (& git status --porcelain --untracked-files=no 2>$null | Measure-Object).Count
$envRec = [ordered]@{
    date = (Get-Date -Format "yyyy-MM-dd HH:mm")
    computer = $cs.Manufacturer + " " + $cs.Model
    cpu = $cpu.Name.Trim()
    cores = $cpu.NumberOfCores
    logicalCpus = $cpu.NumberOfLogicalProcessors
    cpuMaxMHz = $cpu.MaxClockSpeed
    memoryGiB = [math]::Round($cs.TotalPhysicalMemory / 1GB, 1)
    memoryModules = ($mem | ForEach-Object { "{0} GiB {1} MT/s" -f [math]::Round($_.Capacity / 1GB), $_.ConfiguredClockSpeed }) -join ", "
    gpus = ($gpus | ForEach-Object { "{0} (driver {1}, {2:yyyy-MM-dd}) {3}x{4} {5} Hz" -f $_.Name, $_.DriverVersion, $_.DriverDate, $_.CurrentHorizontalResolution, $_.CurrentVerticalResolution, $_.CurrentRefreshRate }) -join " | "
    screens = $screens -join ", "
    displayScalePercent = $(if ($dpi) { [math]::Round($dpi / 96 * 100) } else { "unknown" })
    os = $os.Caption + " " + $os.Version + " build " + $os.BuildNumber
    powerLine = [string]$power.PowerLineStatus
    batteryPercent = $(if ($power.BatteryChargeStatus -eq "NoSystemBattery") { "no battery" } else { [math]::Round($power.BatteryLifePercent * 100) })
    powerScheme = $scheme
    java = (& cmd /c "java -version 2>&1" | Out-String).Trim()
    node = (& node --version).Trim()
    chrome = (Get-Item $chrome).VersionInfo.ProductVersion
    repoRevision = $rev
    repoDirtyFiles = $dirty
    reps = $Reps
    cpuCopies = (-not $GpuOnly)
}
$envRec | ConvertTo-Json | Set-Content -Path (Join-Path $Out "env.json") -Encoding UTF8
($envRec.GetEnumerator() | ForEach-Object { "{0}: {1}" -f $_.Key, $_.Value }) | Set-Content -Path (Join-Path $Out "env.txt") -Encoding UTF8
Get-Content (Join-Path $Out "env.txt") | ForEach-Object { Write-Host "  $_" }
if ($power.PowerLineStatus -ne "Online") { Write-Step "WARNING: not on AC power. Plug the charger in and run again for the record (continuing)." }

# ---- keep the PC awake while measuring ----
Add-Type -Namespace LowEnd -Name Power -MemberDefinition '[DllImport("kernel32.dll")] public static extern uint SetThreadExecutionState(uint flags);'
[void][LowEnd.Power]::SetThreadExecutionState([uint32]2147483651) # ES_CONTINUOUS | ES_SYSTEM_REQUIRED | ES_DISPLAY_REQUIRED

try {
    Write-Step "building the bench classpath (gradlew :core:profileClasspath)"
    & "$root\gradlew.bat" ":core:profileClasspath" "--console=plain" "-q"
    if ($LASTEXITCODE -ne 0) { throw "gradlew :core:profileClasspath failed" }

    $env:REPS = [string]$Reps
    if ($GpuOnly) { Remove-Item Env:PAIR_CPU -ErrorAction SilentlyContinue } else { $env:PAIR_CPU = "all" }
    if ($Smoke) { $env:PAIR_SCENARIOS = "showcase/hover/gl showcase/hover/cpu" }
    elseif ($Scenarios -ne "") { $env:PAIR_SCENARIOS = $Scenarios }
    else { Remove-Item Env:PAIR_SCENARIOS -ErrorAction SilentlyContinue }
    $outUnix = (& $Bash -lc "cygpath -u '$Out'").Trim()
    $rootUnix = (& $Bash -lc "cygpath -u '$root'").Trim()
    Write-Step "running the pair stage (display check, then $Reps alternating rounds). Progress: $Out\progress.txt"
    & $Bash -lc "cd '$rootUnix' && core/src/benchmark/other_engines/run-matrix.sh '$outUnix' pair"
    if ($LASTEXITCODE -ne 0) { throw "run-matrix.sh pair failed (see $Out\pair-err.log)" }
    if (-not (Test-Path (Join-Path $Out "pair.md"))) { throw "pair.md was not written (see $Out\pair-err.log)" }

    if ($Audit) {
        Write-Step "running CompareRunMain audit"
        $cp = (Get-Content (Join-Path $Out "snap\cp.txt") -Raw).Trim()
        & java "-Dfile.encoding=UTF-8" -cp $cp io.github.bulixengine.benchmark.engine_comparison.CompareRunMain audit (Join-Path $Out "audit.md") | Out-Null
    }
} finally {
    [void][LowEnd.Power]::SetThreadExecutionState([uint32]2147483648) # ES_CONTINUOUS: back to normal
}

# ---- package ----
$zip = "$Out.zip"
$items = Get-ChildItem $Out | Where-Object { $_.Name -notin @("snap", "pair-export") }
if (Test-Path $zip) { Remove-Item $zip -Force }
Compress-Archive -Path ($items | ForEach-Object { $_.FullName }) -DestinationPath $zip
Write-Step "done: $Out\pair.md"
Write-Host ""
Write-Host "Send this file back: $zip"
