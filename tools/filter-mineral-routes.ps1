<#
.SYNOPSIS
  剔除 Pocket 无法执行的矿物路线，只保留提瓦特地表且动作受支持的路线。

.DESCRIPTION
  路线来自 babalae/bettergi-scripts-list 的 release 分支。矿物路线普遍带 mining、
  combat_script、fight、pick_around 动作，部分位于层岩巨渊、渊下宫、旧日之海等
  Pocket 未实现地图。本脚本原地删除无法执行的路线文件，避免整条路线被执行器拒绝。

.PARAMETER PathingDir
  路线根目录，即 bettergi-scripts-list 的 repo/pathing。
#>
param(
    [Parameter(Mandatory = $true)][string]$PathingDir
)

$ErrorActionPreference = "Stop"
$mineralDir = Join-Path $PathingDir "矿物"
if (-not (Test-Path -LiteralPath $mineralDir)) {
    Write-Warning "没有矿物路线目录：$mineralDir"
    exit 0
}

# 与 PathAction 中 supported = true 的动作保持一致。
$supported = @(
    "", "stop_flying", "force_tp", "log_output", "use_gadget",
    "hydro_collect", "electro_collect", "anemo_collect", "pyro_collect",
    "mining", "combat_script", "fight", "pick_around"
)

$kept = 0
$removed = 0
Get-ChildItem -LiteralPath $mineralDir -Recurse -File -Filter *.json | ForEach-Object {
    $file = $_
    $keep = $true
    $json = $null
    try {
        $json = Get-Content -LiteralPath $file.FullName -Raw -Encoding UTF8 | ConvertFrom-Json
    } catch {
        $keep = $false
    }
    if ($keep) {
        $mapName = [string]$json.info.map_name
        if ([string]::IsNullOrWhiteSpace($mapName)) { $mapName = "Teyvat" }
        if ($mapName -ne "Teyvat") { $keep = $false }
    }
    if ($keep) {
        foreach ($point in $json.positions) {
            $action = [string]$point.action
            if ($action -and ($supported -notcontains $action)) {
                $keep = $false
                break
            }
        }
    }
    if ($keep) {
        $kept++
    } else {
        Remove-Item -LiteralPath $file.FullName -Force
        $removed++
    }
}

Write-Host "矿物路线过滤完成：保留 $kept 条，剔除 $removed 条"
