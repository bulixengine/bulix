# Run the CI steps (.github/workflows/build.yml) on Linux via WSL, from Windows.
# See scripts/ci-linux.sh for what is reproduced and why.
#
#   powershell -File scripts/ci-linux.ps1            # default WSL distro (Ubuntu)
#   powershell -File scripts/ci-linux.ps1 -Distro Ubuntu
#   powershell -File scripts/ci-linux.ps1 -CiGates   # also costGate + retained heap (push CI)
#   powershell -File scripts/ci-linux.ps1 -Full      # also costGate + all memory and latency checks
#
# Default runs build test (GL and Vulkan on Mesa under Xvfb), Wayland (Weston) and JS WPT.
#
# NOTE: keep this file ASCII-only (Windows PowerShell 5.1 reads BOM-less UTF-8 as ANSI).
param([string]$Distro = "Ubuntu", [switch]$Full, [switch]$CiGates)

$ErrorActionPreference = "Stop"
if ($Full -and $CiGates) { throw "Choose either -Full or -CiGates." }
$root = Split-Path -Parent $PSScriptRoot
$wslRoot = (& wsl -d $Distro -- wslpath -a ($root -replace '\\', '/')).Trim()
if (-not $wslRoot) { Write-Error "wsl / distro '$Distro' not available"; exit 2 }

# Snapshot of what CI would check out: tracked + non-ignored files as git blobs (LF), built with a temporary index.
# (WSL git cannot read a git worktree, and the Windows working tree has CRLF which breaks ./gradlew on Linux.)
$tempBase = Join-Path $env:TEMP "efl-ci-$([guid]::NewGuid())"
$tar = "$tempBase.tar"
$idx = "$tempBase.index"
$originalIndex = $env:GIT_INDEX_FILE
try {
    $env:GIT_INDEX_FILE = $idx
    # Start from HEAD so tracked files that .gitignore matches (added with -f) are kept, as in CI's checkout.
    git -C $root read-tree HEAD | Out-Null
    if ($LASTEXITCODE) { throw "git read-tree failed" }
    git -C $root add -A | Out-Null
    if ($LASTEXITCODE) { throw "git add failed" }
    $tree = (git -C $root write-tree).Trim()
    if ($LASTEXITCODE -or !$tree) { throw "git write-tree failed" }
    # git archive applies core.autocrlf (CRLF on Windows); turn it off so the snapshot keeps the LF blobs a CI checkout gets.
    git -C $root -c core.autocrlf=false archive --format=tar -o $tar $tree
    if ($LASTEXITCODE) { throw "git archive failed" }
    $env:GIT_INDEX_FILE = $originalIndex
    $wslTar = (& wsl -d $Distro -- wslpath -a ($tar.Replace('\', '/'))).Trim()
    if ($LASTEXITCODE -or !$wslTar) { throw "wslpath failed" }

    # .gitattributes keeps *.sh in LF, including in a Windows checkout.
    $fullFlag = [int]$Full.IsPresent
    $ciFlag = [int]$CiGates.IsPresent
    & wsl -d $Distro -- env "EFL_CI_ARCHIVE=$wslTar" "EFL_CI_FULL=$fullFlag" "EFL_CI_GATES=$ciFlag" bash "$wslRoot/scripts/ci-linux.sh"
    $status = $LASTEXITCODE
} finally {
    $env:GIT_INDEX_FILE = $originalIndex
    Remove-Item -LiteralPath $idx, $tar -ErrorAction SilentlyContinue
}
exit $status
