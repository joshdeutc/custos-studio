<#
.SYNOPSIS
    Attend que l'APK de release de Custos Studio soit publié sur GitHub SANS utiliser `gh`,
    le télécharge via HTTPS, l'installe via ADB (USB ou Tailscale) et purge l'APK temporaire (Zéro-Trace).

.EXAMPLE
    .\wait_and_download_release.ps1 -Tag "latest" -Install -Device "100.104.70.72:5555"
    .\wait_and_download_release.ps1 -Tag "v1.9" -Install -Device "qc4dbuv8emzh6575"
#>

param(
    [string]$Repo = "joshdeutc/custos-studio",
    [string]$Tag = "latest",
    [string[]]$Assets = @("app-basic-release.apk"),
    [int]$PollSeconds = 60,
    [int]$TimeoutMinutes = 120,
    [switch]$Install,
    [string]$Device = "",
    [switch]$KeepApks
)

$ErrorActionPreference = "Stop"

function Get-AssetUrl {
    param([string]$RepoName, [string]$ReleaseTag, [string]$AssetName)
    if ($ReleaseTag -eq "latest") {
        return "https://github.com/$RepoName/releases/latest/download/$AssetName"
    }
    $cleanTag = if ($ReleaseTag.StartsWith("v")) { $ReleaseTag } else { "v$ReleaseTag" }
    return "https://github.com/$RepoName/releases/download/$cleanTag/$AssetName"
}

function Test-UrlReady {
    param([string]$Url)
    & curl.exe -f -s -I -L --max-time 20 $Url 2>$null | Out-Null
    return ($LASTEXITCODE -eq 0)
}

$deadline = (Get-Date).AddMinutes($TimeoutMinutes)
Write-Host "=================================================================" -ForegroundColor Cyan
Write-Host "  WAIT & DOWNLOAD RELEASE - CUSTOS STUDIO ($Tag)" -ForegroundColor Cyan
Write-Host "  Repo: $Repo | SANS gh (HTTPS direct)" -ForegroundColor Cyan
Write-Host "=================================================================" -ForegroundColor Cyan

$allReady = $false
while ((Get-Date) -lt $deadline) {
    $ts = Get-Date -Format "HH:mm:ss"
    $missing = @()
    foreach ($asset in $Assets) {
        if (-not (Test-UrlReady -Url (Get-AssetUrl -RepoName $Repo -ReleaseTag $Tag -AssetName $asset))) {
            $missing += $asset
        }
    }
    if ($missing.Count -eq 0) {
        Write-Host "[$ts] [OK] APK Custos Studio disponible sur GitHub Release !" -ForegroundColor Green
        $allReady = $true
        break
    }
    Write-Host "[$ts] En attente ($($missing -join ', '))... nouvel essai dans ${PollSeconds}s" -ForegroundColor White
    Start-Sleep -Seconds $PollSeconds
}
if (-not $allReady) { throw "Timeout atteint (${TimeoutMinutes} min) : release $Repo ($Tag) non disponible." }

$tempDir = Join-Path $PSScriptRoot "temp_release_download"
if (Test-Path $tempDir) { Remove-Item -Path $tempDir -Recurse -Force }
New-Item -ItemType Directory -Path $tempDir -Force | Out-Null

try {
    Write-Host "`n[1/2] Téléchargement..." -ForegroundColor Yellow
    $downloaded = @()
    foreach ($asset in $Assets) {
        $url = Get-AssetUrl -RepoName $Repo -ReleaseTag $Tag -AssetName $asset
        $outPath = Join-Path $tempDir $asset
        & curl.exe -f -s -L -o $outPath $url
        if ($LASTEXITCODE -ne 0 -or -not (Test-Path $outPath) -or ((Get-Item $outPath).Length -lt 100000)) {
            throw "Échec du téléchargement de $asset ($url)."
        }
        Write-Host "  [OK] $asset ($([math]::Round((Get-Item $outPath).Length / 1MB, 2)) Mo)" -ForegroundColor Green
        $downloaded += $outPath
    }

    if ($Install) {
        Write-Host "`n[2/2] Installation via ADB..." -ForegroundColor Yellow
        $adb = if (Get-Command adb -ErrorAction SilentlyContinue) { "adb" }
               elseif (Test-Path "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe") { "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" }
               else { throw "ADB introuvable." }

        $prevEap = $ErrorActionPreference; $ErrorActionPreference = "Continue"
        & $adb start-server 2>&1 | Out-Null
        $ErrorActionPreference = $prevEap

        $targetDevice = $Device
        if (-not $targetDevice) {
            $prevEap = $ErrorActionPreference; $ErrorActionPreference = "Continue"
            $devOut = & $adb devices 2>&1 | Out-String
            $ErrorActionPreference = $prevEap
            if ($devOut -match "(\S+)\s+device\b") { $targetDevice = $matches[1] }
            else { throw "Aucun appareil ADB autorisé détecté." }
        } elseif ($targetDevice -match ":") {
            $prevEap = $ErrorActionPreference; $ErrorActionPreference = "Continue"
            & $adb connect $targetDevice 2>&1 | Out-Null
            $ErrorActionPreference = $prevEap
        }

        Write-Host "  Appareil cible : $targetDevice" -ForegroundColor Gray
        foreach ($apkPath in $downloaded) {
            $name = Split-Path -Leaf $apkPath
            Write-Host "  Installation de $name..." -ForegroundColor Gray
            $res = & $adb -s $targetDevice install -r $apkPath 2>&1 | Out-String
            if ($res -notmatch "Success") { throw "Échec installation de $name :`n$res" }
            Write-Host "  [OK] $name installé (Success)" -ForegroundColor Green
        }
    } else {
        Write-Host "`n[2/2] APKs prêts dans : $tempDir" -ForegroundColor Cyan
    }
} finally {
    if ($Install -and -not $KeepApks -and (Test-Path $tempDir)) {
        Remove-Item -Path $tempDir -Recurse -Force -ErrorAction SilentlyContinue
        Write-Host "`n[Zéro-Trace] Dossier temporaire purgé : $tempDir" -ForegroundColor Gray
    }
}
