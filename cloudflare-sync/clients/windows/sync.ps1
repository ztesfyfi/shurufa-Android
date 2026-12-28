# ============================================================
#  RIME 配置同步 · Windows
#  用法：双击同目录下的「同步.bat」即可
#  只想改配置的话，只改下面两行
# ============================================================

[CmdletBinding()]
param(
    [switch]$Push,      # 把本机文件上传到云端（本机改过配置时用）
    [switch]$Deploy     # 同步完顺便让小狼毫重新部署
)

# ===== 只改下面两行 =====
$BaseUrl = "https://你的-worker-地址.workers.dev"
$Token   = "你的同步密码"
# ========================

$ErrorActionPreference = "Stop"
$RimeDir  = Join-Path $env:APPDATA "Rime"
$stamp    = Get-Date -Format "yyyyMMdd_HHmmss"
$backup   = Join-Path $RimeDir "_backup\$stamp"
$headers  = @{ Authorization = "Bearer $Token" }
$BaseUrl  = $BaseUrl.TrimEnd("/")

if (-not $BaseUrl.StartsWith("https://", [System.StringComparison]::OrdinalIgnoreCase)) {
    Write-Host "同步仅允许 HTTPS Worker 地址。" -ForegroundColor Red
    exit 1
}
if ([string]::IsNullOrWhiteSpace($Token) -or $Token.Length -lt 32 -or $Token -eq "你的同步密码") {
    Write-Host "请先配置至少 32 个字符的 SYNC_TOKEN；不要使用免密模式。" -ForegroundColor Red
    exit 1
}

if (-not (Test-Path $RimeDir)) {
    Write-Host "找不到 RIME 用户目录：$RimeDir" -ForegroundColor Red
    Write-Host "请先安装小狼毫并运行一次。" -ForegroundColor Red
    exit 1
}

function Get-LocalHash([string]$path) {
    if (-not (Test-Path $path)) { return "" }
    return (Get-FileHash -Path $path -Algorithm SHA256).Hash.ToLower().Substring(0, 16)
}

function Save-Utf8NoBom([string]$path, [string]$text) {
    $enc = New-Object System.Text.UTF8Encoding($false)
    [System.IO.File]::WriteAllText($path, $text, $enc)
}

function Get-BodyText($resp) {
    if ($resp.RawContentStream) {
        return [System.Text.Encoding]::UTF8.GetString($resp.RawContentStream.ToArray())
    }
    return $resp.Content
}

function Find-Weasel {
    $k = "HKCU:\Software\Rime\Weasel"
    if (Test-Path $k) {
        $root = (Get-ItemProperty $k -ErrorAction SilentlyContinue).WeaselRoot
        if ($root) {
            $exe = Join-Path $root "WeaselDeployer.exe"
            if (Test-Path $exe) { return $exe }
        }
    }
    $pats = @(
        "$env:ProgramFiles\Rime\weasel-*\WeaselDeployer.exe",
        "${env:ProgramFiles(x86)}\Rime\weasel-*\WeaselDeployer.exe"
    )
    foreach ($p in $pats) {
        $f = Get-ChildItem -Path $p -ErrorAction SilentlyContinue | Select-Object -First 1
        if ($f) { return $f.FullName }
    }
    return $null
}

# ---------- 推送模式：本机 → 云端 ----------
if ($Push) {
    Write-Host "`n=== 上传本机配置到云端 ===" -ForegroundColor Cyan
    $files = Get-ChildItem -Path $RimeDir -File |
             Where-Object { $_.Extension -in ".yaml", ".txt" -and $_.Name -ne "installation.yaml" }
    if ($files.Count -eq 0) { Write-Host "没有可上传的文件"; exit 0 }

    foreach ($f in $files) {
        $url = "$BaseUrl/api/files/" + [uri]::EscapeDataString($f.Name)
        try {
            $body = [System.IO.File]::ReadAllText($f.FullName, [System.Text.Encoding]::UTF8)
            $bytes = [System.Text.Encoding]::UTF8.GetBytes($body)
            $r = Invoke-RestMethod -Uri $url -Method Put -Headers $headers -Body $bytes -ContentType "text/plain;charset=utf-8"
            if ($r.changed) { Write-Host ("  已上传  " + $f.Name) -ForegroundColor Green }
            else            { Write-Host ("  未变化  " + $f.Name) -ForegroundColor DarkGray }
        } catch {
            Write-Host ("  失败    " + $f.Name + " : " + $_.Exception.Message) -ForegroundColor Red
        }
        Start-Sleep -Milliseconds 150
    }
    Write-Host "`n上传完成。" -ForegroundColor Cyan
    exit 0
}

# ---------- 拉取模式：云端 → 本机 ----------
Write-Host "`n=== 从云端同步到本机 ===" -ForegroundColor Cyan

try {
    $resp = Invoke-WebRequest -Uri "$BaseUrl/api/manifest.txt" -Headers $headers -UseBasicParsing
    $listText = Get-BodyText $resp
} catch {
    Write-Host "无法连接到云端：" $_.Exception.Message -ForegroundColor Red
    Write-Host "本地配置保持不变，不影响打字。" -ForegroundColor Yellow
    exit 1
}

$lines = $listText -split "`r?`n"
$changed = 0
$skipped = 0

foreach ($line in $lines) {
    if ([string]::IsNullOrWhiteSpace($line)) { continue }
    $parts = $line -split "`t"
    if ($parts.Count -lt 2) { continue }
    $name = $parts[0]
    $remoteHash = $parts[1]
    $target = Join-Path $RimeDir $name

    if ((Get-LocalHash $target) -eq $remoteHash) {
        $skipped++
        continue
    }

    if (Test-Path $target) {
        New-Item -ItemType Directory -Force -Path $backup | Out-Null
        Copy-Item $target (Join-Path $backup $name) -Force
    }

    try {
        $fr = Invoke-WebRequest -Uri ("$BaseUrl/api/files/" + [uri]::EscapeDataString($name)) -Headers $headers -UseBasicParsing
        $text = Get-BodyText $fr
        Save-Utf8NoBom $target $text
        Write-Host ("  已更新  " + $name) -ForegroundColor Green
        $changed++
    } catch {
        Write-Host ("  下载失败 " + $name + "，保留本地版本") -ForegroundColor Red
    }
}

Write-Host ""
Write-Host ("完成：更新 $changed 个，已是最新 $skipped 个") -ForegroundColor Cyan
if (Test-Path $backup) { Write-Host ("旧版本已备份到 " + $backup) -ForegroundColor DarkGray }

if ($Deploy) {
    $exe = Find-Weasel
    if ($exe) {
        Start-Process -FilePath $exe -ArgumentList "/deploy" -Wait
        Write-Host "已触发小狼毫重新部署" -ForegroundColor Green
    } else {
        Write-Host "没找到 WeaselDeployer，请手动右键输入法图标 → 重新部署" -ForegroundColor Yellow
    }
} elseif ($changed -gt 0) {
    Write-Host "提示：改动需要重新部署才生效，右键输入法图标 → 重新部署" -ForegroundColor Yellow
}
