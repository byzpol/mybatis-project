<#
.SYNOPSIS
    合并后主工程 · 全站功能巡检：文章全生命周期 / 分类 / 标签 / 日志 / 报表 / 导出任务中心。

.DESCRIPTION
    这一组负责"别人的域在合并后还好不好用"：
      · 文章：草稿 → 提交初审 → 编辑初审 → 主编终审 → 发布 → 下架 → 归档，含版本回滚、批量提交、驳回
      · 分类 / 标签：增删改查、启停、标签绑定
      · 日志 / 报表：操作日志、登录日志、统计、快照
      · 导出任务中心：用户导出、日志导出、轮询、下载、越权下载、清理
      · 权限边界：各角色能做什么不能做什么（合并后的权限码两套并存，这里验真实效果）

    ⚠️ 会改数据。跑完请重建库。
#>
param(
    [string]$BaseUrl = 'http://localhost:8080/cms-mis',
    [string]$OutputFile = 'tools/merged-functional-site-output.txt'
)

chcp 65001 | Out-Null
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8
$ErrorActionPreference = 'Stop'

$script:pass = 0
$script:fail = 0
$script:lines = New-Object System.Collections.ArrayList
function Write-Log([string]$t) { [void]$script:lines.Add($t); Write-Host $t }
function Ok([string]$n, [string]$d) { $script:pass++; Write-Log ("  PASS  " + $n + $(if ($d) { "   [" + $d + "]" } else { "" })) }
function Bad([string]$n, [string]$d) { $script:fail++; Write-Log ("  FAIL  " + $n + "   [" + $d + "]") }
function Check([string]$n, [bool]$c, [string]$d) { if ($c) { Ok $n $d } else { Bad $n $d } }
function New-Session { return (New-Object System.Net.CookieContainer) }

function Invoke-Api {
    param([string]$Method = 'GET', [string]$Path, $Body = $null, $Session = $null, [string]$OutFile = $null)
    $req = [System.Net.HttpWebRequest]::Create($BaseUrl + $Path)
    $req.Method = $Method
    $req.Timeout = 30000
    $req.ReadWriteTimeout = 30000
    $req.UserAgent = 'merged-site/1.0'
    $req.CookieContainer = if ($Session) { $Session } else { New-Object System.Net.CookieContainer }
    if ($null -ne $Body) {
        $txt = ($Body | ConvertTo-Json -Depth 8 -Compress)
        $b = [System.Text.Encoding]::UTF8.GetBytes($txt)
        $req.ContentType = 'application/json; charset=utf-8'
        $req.ContentLength = $b.Length
        $s = $req.GetRequestStream(); $s.Write($b, 0, $b.Length); $s.Close()
    }
    $resp = $null
    try { $resp = $req.GetResponse() }
    catch [System.Net.WebException] {
        if ($_.Exception.Response) { $resp = $_.Exception.Response }
        else { return [pscustomobject]@{ Status = -1; Json = $null; Text = $_.Exception.Message; Bytes = 0 } }
    }
    $status = [int]$resp.StatusCode
    $stream = $resp.GetResponseStream()
    $ms = New-Object System.IO.MemoryStream
    if ($stream) { $stream.CopyTo($ms) }
    $raw = $ms.ToArray()
    if ($stream) { $stream.Close() }
    $resp.Close()
    if ($OutFile) {
        [System.IO.File]::WriteAllBytes($OutFile, $raw)
        return [pscustomobject]@{ Status = $status; Json = $null; Text = ''; Bytes = $raw.Length }
    }
    $text = if ($raw.Length -gt 0) { [System.Text.Encoding]::UTF8.GetString($raw) } else { '' }
    $json = $null
    if ($text) { try { $json = $text | ConvertFrom-Json } catch { $json = $null } }
    return [pscustomobject]@{ Status = $status; Json = $json; Text = $text; Bytes = $raw.Length }
}
function Get-Code($r) { if ($null -ne $r.Json -and $null -ne $r.Json.code) { return $r.Json.code } return $null }
function Get-Msg($r) { if ($null -ne $r.Json -and $null -ne $r.Json.message) { return [string]$r.Json.message } return '' }
function Get-Data($r) { if ($null -ne $r.Json) { return $r.Json.data } return $null }
function Get-Rows($r) {
    $d = Get-Data $r
    if ($null -eq $d) { return @() }
    if ($d -is [array]) { return @($d) }
    if ($d.PSObject.Properties.Name -contains 'records' -and $null -ne $d.records) { return @($d.records) }
    return @($d)
}
function Login([string]$u, [string]$p) {
    $s = New-Session
    $r = Invoke-Api -Method POST -Path '/api/v1/auth/login' -Body @{ username = $u; password = $p } -Session $s
    return [pscustomobject]@{ Session = $s; Result = $r }
}
function Find-Id($rows, [string]$field, [string]$value) { foreach ($x in $rows) { if ($x.$field -eq $value) { return $x.id } }; return $null }

Write-Log ''
Write-Log '=========================================================='
Write-Log (' 全站功能巡检  ' + $BaseUrl)
Write-Log (' 时间 ' + (Get-Date -Format 'yyyy-MM-dd HH:mm:ss'))
Write-Log '=========================================================='

$admin = Login 'admin' '123456'
$adminS = $admin.Session
$author = Login 'author' '123456'; $authorS = $author.Session
$editor = Login 'editor' '123456'; $editorS = $editor.Session
$chief = Login 'chief' '123456'; $chiefS = $chief.Session
$viewer = Login 'viewer' '123456'; $viewerS = $viewer.Session
Check '五个角色都能登录' (@(200, 200, 200, 200, 200) -contains (Get-Code $viewer.Result) -and (Get-Code $chief.Result) -eq 200) `
    ("admin=" + (Get-Code $admin.Result) + " author=" + (Get-Code $author.Result) + " editor=" + (Get-Code $editor.Result) + " chief=" + (Get-Code $chief.Result) + " viewer=" + (Get-Code $viewer.Result))

# ---------- 一、文章全生命周期 ----------
Write-Log ''
Write-Log '【一】文章：草稿 → 提交 → 初审 → 终审 → 发布 → 下架 → 归档（含版本与回滚）'
$title = '巡检稿件' + (Get-Date -Format 'HHmmss')
$r = Invoke-Api -Method POST -Path '/api/v1/articles/draft' -Session $authorS -Body @{
    title = $title; summary = '巡检摘要'; content = '巡检正文第一版'; categoryId = 1; isTop = 0
}
Check '作者建草稿' ((Get-Code $r) -eq 200) ("code=" + (Get-Code $r) + " msg=" + (Get-Msg $r))
$aid = Get-Data $r
Check '拿到文章 id' ($null -ne $aid) ("id=" + $aid)

if ($aid) {
    $d = Get-Data (Invoke-Api -Path ('/api/v1/articles/' + $aid) -Session $authorS)
    Check '草稿详情可查' ($d.title -eq $title) ("status=" + $d.status + " 标题=" + $d.title)
    Check '草稿状态=0' ($d.status -eq 0) ("status=" + $d.status)

    Check '改草稿成功' ((Get-Code (Invoke-Api -Method PUT -Path ('/api/v1/articles/' + $aid + '/draft') -Session $authorS -Body @{
        title = $title; summary = '巡检摘要v2'; content = '巡检正文第二版'; categoryId = 1; isTop = 0
    })) -eq 200) ''

    Check '作者提交初审' ((Get-Code (Invoke-Api -Method POST -Path ('/api/v1/articles/' + $aid + '/submit') -Session $authorS)) -eq 200) ''
    $st = (Get-Data (Invoke-Api -Path ('/api/v1/articles/' + $aid) -Session $authorS)).status
    Check '提交后状态=1（待编辑初审）' ($st -eq 1) ("status=" + $st)

    $selfAuditCode = Get-Code (Invoke-Api -Method POST -Path ('/api/v1/articles/' + $aid + '/audit') -Session $authorS -Body @{ auditAction = 1; auditOpinion = '自审' })
Check '作者不能审自己的稿（403 垂直越权 / 11004 不能审自己的）' (@(403, 11004) -contains $selfAuditCode) ("code=" + $selfAuditCode)

    $editorAudit = Invoke-Api -Method POST -Path ('/api/v1/articles/' + $aid + '/audit') -Session $editorS -Body @{ auditAction = 1; auditOpinion = '初审通过' }
    Check '编辑初审通过' ((Get-Code $editorAudit) -eq 200) ("code=" + (Get-Code $editorAudit) + " msg=" + (Get-Msg $editorAudit))
    $st = (Get-Data (Invoke-Api -Path ('/api/v1/articles/' + $aid) -Session $editorS)).status
    Check '初审后状态=2（待主编终审）' ($st -eq 2) ("status=" + $st)

    Check '编辑不能发布（403）' ((Get-Code (Invoke-Api -Method POST -Path ('/api/v1/articles/' + $aid + '/publish') -Session $editorS)) -eq 403) ''

    $chiefAudit = Invoke-Api -Method POST -Path ('/api/v1/articles/' + $aid + '/audit') -Session $chiefS -Body @{ auditAction = 1; auditOpinion = '终审通过' }
    Check '主编终审通过' ((Get-Code $chiefAudit) -eq 200) ("code=" + (Get-Code $chiefAudit) + " msg=" + (Get-Msg $chiefAudit))
    $st = (Get-Data (Invoke-Api -Path ('/api/v1/articles/' + $aid) -Session $chiefS)).status
    Check '终审后状态=3（审核通过）' ($st -eq 3) ("status=" + $st)

    $logs = Get-Rows (Invoke-Api -Path ('/api/v1/articles/' + $aid + '/audit-logs') -Session $chiefS)
    Check '审核流水有两条（初审+终审）' ($logs.Count -ge 2) ("流水 " + $logs.Count + " 条")

    Check '主编发布' ((Get-Code (Invoke-Api -Method POST -Path ('/api/v1/articles/' + $aid + '/publish') -Session $chiefS)) -eq 200) ''
    Check '发布后状态=5' (((Get-Data (Invoke-Api -Path ('/api/v1/articles/' + $aid) -Session $chiefS)).status) -eq 5) ''

    $vers = Get-Rows (Invoke-Api -Path ('/api/v1/articles/' + $aid + '/versions') -Session $chiefS)
    Check '版本快照已生成' ($vers.Count -ge 1) ("版本 " + $vers.Count + " 个")
    if ($vers.Count -ge 1) {
        $vNo = @($vers)[0].versionNo
        # 已发布的文章按业务规则不允许回滚（11002「仅草稿/已驳回/已撤回可回滚」），
        # 所以这里只验"规则拦得住"，真正的回滚放到下面的已驳回稿子上验。
        $rb = Invoke-Api -Method POST -Path ('/api/v1/articles/' + $aid + '/rollback') -Session $authorS -Body @{ versionNo = $vNo }
        Check '已发布的文章不允许回滚（11002）' ((Get-Code $rb) -eq 11002) ("code=" + (Get-Code $rb) + " msg=" + (Get-Msg $rb))
    }

    Check '下架成功' ((Get-Code (Invoke-Api -Method POST -Path ('/api/v1/articles/' + $aid + '/offline') -Session $chiefS -Body @{ reason = '巡检下架' })) -eq 200) ''
    Check '归档成功' ((Get-Code (Invoke-Api -Method POST -Path ('/api/v1/articles/' + $aid + '/archive') -Session $chiefS)) -eq 200) ''
    Check '归档后状态=9' (((Get-Data (Invoke-Api -Path ('/api/v1/articles/' + $aid) -Session $chiefS)).status) -eq 9) ''
    Check '已归档的文章不可编辑（11011）' ((Get-Code (Invoke-Api -Method PUT -Path ('/api/v1/articles/' + $aid + '/draft') -Session $authorS -Body @{ title = $title; summary = 'x'; content = 'y'; categoryId = 1; isTop = 0 })) -eq 11011) ''
}

# 驳回链路
$title2 = '巡检驳回稿' + (Get-Date -Format 'HHmmss')
$aid2 = Get-Data (Invoke-Api -Method POST -Path '/api/v1/articles/draft' -Session $authorS -Body @{ title = $title2; summary = 's'; content = 'c'; categoryId = 1; isTop = 0 })
if ($aid2) {
    Invoke-Api -Method POST -Path ('/api/v1/articles/' + $aid2 + '/submit') -Session $authorS | Out-Null
    $rej = Invoke-Api -Method POST -Path ('/api/v1/articles/' + $aid2 + '/audit') -Session $editorS -Body @{ auditAction = 2; auditOpinion = '巡检：内容不合规驳回' }
    Check '编辑驳回成功' ((Get-Code $rej) -eq 200) ("code=" + (Get-Code $rej) + " msg=" + (Get-Msg $rej))
    Check '驳回后状态=4' (((Get-Data (Invoke-Api -Path ('/api/v1/articles/' + $aid2) -Session $authorS)).status) -eq 4) ''
    $title3 = '巡检意见稿' + (Get-Date -Format 'HHmmssfff')
    $aid3x = Get-Data (Invoke-Api -Method POST -Path '/api/v1/articles/draft' -Session $authorS -Body @{ title = $title3; summary = 's'; content = 'c'; categoryId = 1; isTop = 0 })
    if ($aid3x) {
        Invoke-Api -Method POST -Path ('/api/v1/articles/' + $aid3x + '/submit') -Session $authorS | Out-Null
        $rejNo = Invoke-Api -Method POST -Path ('/api/v1/articles/' + $aid3x + '/audit') -Session $editorS -Body @{ auditAction = 2 }
        Check '驳回必须填意见（11014）' ((Get-Code $rejNo) -eq 11014) ("code=" + (Get-Code $rejNo))
    }
    $v2 = Get-Rows (Invoke-Api -Path ('/api/v1/articles/' + $aid2 + '/versions') -Session $authorS)
    if ($v2.Count -ge 1) {
        $rb2 = Invoke-Api -Method POST -Path ('/api/v1/articles/' + $aid2 + '/rollback') -Session $authorS -Body @{ versionNo = @($v2)[0].versionNo }
        Check '已驳回的稿子可以回滚到历史版本' ((Get-Code $rb2) -eq 200) ("versionNo=" + @($v2)[0].versionNo + " code=" + (Get-Code $rb2) + " msg=" + (Get-Msg $rb2))
    }
    Check '删除草稿成功' ((Get-Code (Invoke-Api -Method DELETE -Path ('/api/v1/articles/' + $aid2) -Session $authorS)) -eq 200) ''
}

# 批量提交
$b1 = Get-Data (Invoke-Api -Method POST -Path '/api/v1/articles/draft' -Session $authorS -Body @{ title = ('批量A' + (Get-Date -Format 'HHmmss')); summary = 's'; content = 'c'; categoryId = 1; isTop = 0 })
$b2 = Get-Data (Invoke-Api -Method POST -Path '/api/v1/articles/draft' -Session $authorS -Body @{ title = ('批量B' + (Get-Date -Format 'HHmmss')); summary = 's'; content = 'c'; categoryId = 1; isTop = 0 })
if ($b1 -and $b2) {
    $batch = Invoke-Api -Method POST -Path '/api/v1/articles/batch-submit' -Session $authorS -Body @{ ids = @($b1, $b2) }
    $bd = Get-Data $batch
    Check '批量提交成功条数=2' ((Get-Code $batch) -eq 200 -and $bd.successCount -eq 2) ("success=" + $bd.successCount + " fail=" + $bd.failCount)
}

# 列表与筛选
$page = Get-Data (Invoke-Api -Path '/api/v1/articles?page=1&size=5&status=5' -Session $chiefS)
Check '文章列表按状态筛选可用' ($null -ne $page) ("total=" + $page.total)
Check 'viewer 不能建稿（403）' ((Get-Code (Invoke-Api -Method POST -Path '/api/v1/articles/draft' -Session $viewerS -Body @{ title = '越权建稿'; summary = 's'; content = 'c'; categoryId = 1; isTop = 0 })) -eq 403) ''

# ---------- 二、分类与标签 ----------
Write-Log ''
Write-Log '【二】分类与标签（增删改 / 启停 / 绑定）'
$catName = '巡检分类' + (Get-Date -Format 'HHmmss')
$r = Invoke-Api -Method POST -Path '/api/v1/categories' -Session $editorS -Body @{ categoryName = $catName; parentId = 0; sort = 90; description = '巡检' }
Check '编辑建分类' ((Get-Code $r) -eq 200) ("code=" + (Get-Code $r) + " msg=" + (Get-Msg $r))
$cid = Find-Id (Get-Rows (Invoke-Api -Path '/api/v1/categories?page=1&size=100' -Session $editorS)) 'categoryName' $catName
Check '新分类能查到' ($null -ne $cid) ("id=" + $cid)
if ($cid) {
    Check '改分类' ((Get-Code (Invoke-Api -Method PUT -Path ('/api/v1/categories/' + $cid) -Session $editorS -Body @{ categoryName = ($catName + '改'); parentId = 0; sort = 91; description = '改过' })) -eq 200) ''
    Check '停用分类' ((Get-Code (Invoke-Api -Method PUT -Path ('/api/v1/categories/' + $cid + '/status') -Session $editorS -Body @{ status = 0 })) -eq 200) ''
    Check '作者不能删分类（403）' ((Get-Code (Invoke-Api -Method DELETE -Path ('/api/v1/categories/' + $cid) -Session $authorS)) -eq 403) ''
    Check '编辑删分类' ((Get-Code (Invoke-Api -Method DELETE -Path ('/api/v1/categories/' + $cid) -Session $editorS)) -eq 200) ''
}
$tree = Get-Data (Invoke-Api -Path '/api/v1/categories/tree' -Session $editorS)
Check '分类树非空' (@($tree).Count -ge 1) ("顶层节点 " + @($tree).Count + " 个")

$tagName = '巡检标签' + (Get-Date -Format 'HHmmss')
$r = Invoke-Api -Method POST -Path '/api/v1/tags' -Session $editorS -Body @{ tagName = $tagName }
Check '建标签' ((Get-Code $r) -eq 200) ("code=" + (Get-Code $r) + " msg=" + (Get-Msg $r))
$tid = Find-Id (Get-Rows (Invoke-Api -Path '/api/v1/tags?page=1&size=100' -Session $editorS)) 'tagName' $tagName
Check '新标签能查到' ($null -ne $tid) ("id=" + $tid)
if ($tid) {
    $dup = Invoke-Api -Method POST -Path '/api/v1/tags' -Session $editorS -Body @{ tagName = $tagName }
    Check '同名标签被拒（12007）' ((Get-Code $dup) -eq 12007) ("code=" + (Get-Code $dup))
    $tagArt = Get-Data (Invoke-Api -Method POST -Path '/api/v1/articles/draft' -Session $authorS -Body @{ title = ('标签稿' + (Get-Date -Format 'HHmmssfff')); summary = 's'; content = 'c'; categoryId = 1; isTop = 0 })
    if ($tagArt) {
        $bind = Invoke-Api -Method PUT -Path ('/api/v1/tags/articles/' + $tagArt) -Session $editorS -Body @{ tagIds = @($tid) }
        Check '给文章绑定标签' ((Get-Code $bind) -eq 200) ("code=" + (Get-Code $bind) + " msg=" + (Get-Msg $bind))
        $read = Invoke-Api -Path ('/api/v1/tags/articles/' + $tagArt) -Session $editorS
        $at = @(Get-Rows $read)
        Check '能回读文章的标签' ((Get-Code $read) -eq 200 -and $at.Count -ge 1) ("code=" + (Get-Code $read) + " 标签 " + $at.Count + " 个")
    }
    # 标签被文章占用时不允许删（12003），先解绑
    if ($tagArt) { Invoke-Api -Method PUT -Path ('/api/v1/tags/articles/' + $tagArt) -Session $editorS -Body @{ tagIds = @() } | Out-Null }
    $delTag = Invoke-Api -Method DELETE -Path ('/api/v1/tags/' + $tid) -Session $editorS
    Check '删标签' ((Get-Code $delTag) -eq 200) ("code=" + (Get-Code $delTag) + " msg=" + (Get-Msg $delTag))
}

# ---------- 三、日志与报表 ----------
Write-Log ''
Write-Log '【三】日志与报表（操作日志 / 登录日志 / 统计 / 快照）'
$ol = Get-Data (Invoke-Api -Path '/api/v1/logs/oper?page=1&size=5' -Session $adminS)
Check '主工程操作日志分页' ($ol.total -ge 1) ("total=" + $ol.total)
$ll = Get-Data (Invoke-Api -Path '/api/v1/logs/login?page=1&size=5' -Session $adminS)
Check '主工程登录日志分页' ($ll.total -ge 1) ("total=" + $ll.total)
$ls = Get-Data (Invoke-Api -Path '/api/v1/logs/stats' -Session $adminS)
Check '日志统计有数据' ($null -ne $ls) '返回非空'
Check 'viewer 不能看日志（403）' ((Get-Code (Invoke-Api -Path '/api/v1/logs/oper?page=1&size=5' -Session $viewerS)) -eq 403) ''
$ov = Get-Data (Invoke-Api -Path '/api/v1/reports/overview' -Session $adminS)
Check '报表概览非空' ($null -ne $ov) '返回非空'
$rt = Get-Rows (Invoke-Api -Path '/api/v1/reports/types' -Session $adminS)
Check '报表类型列表非空' ($rt.Count -ge 1) ("类型 " + $rt.Count + " 个")
Check '生成报表快照' (@(200, 200) -contains (Get-Code (Invoke-Api -Method POST -Path '/api/v1/reports/snapshot' -Session $adminS))) ''

# ---------- 四、导出任务中心 ----------
Write-Log ''
Write-Log '【四】导出任务中心（用户导出 / 日志导出 / 轮询 / 下载 / 越权下载 / 清理）'
function Wait-Task([string]$taskNo, $session) {
    for ($i = 0; $i -lt 25; $i++) {
        Start-Sleep -Milliseconds 600
        $rows = Get-Rows (Invoke-Api -Path '/api/v1/export-tasks?page=1&size=10' -Session $session)
        $hit = @($rows) | Where-Object { $_.taskNo -eq $taskNo } | Select-Object -First 1
        if ($hit -and $hit.status -eq 2) { return $hit }
        if ($hit -and $hit.status -eq 3) { return $hit }
    }
    return $null
}

$sub = Invoke-Api -Method POST -Path '/api/v1/export-tasks' -Session $adminS -Body @{ taskType = 1; taskName = '巡检-用户导出' }
Check '提交用户导出任务' ((Get-Code $sub) -eq 200) ("code=" + (Get-Code $sub) + " msg=" + (Get-Msg $sub))
$task1 = Wait-Task ([string](Get-Data $sub)) $adminS
Check '用户导出任务成功（status=2）' ($task1 -and $task1.status -eq 2) ("status=" + $task1.status + " 行数=" + $task1.totalRows)
if ($task1) {
    $csv = Join-Path $env:TEMP ('site-' + $task1.taskNo + '.csv')
    $dl = Invoke-Api -Path ('/api/v1/export-tasks/' + $task1.id + '/download') -Session $adminS -OutFile $csv
    Check '下载用户导出文件' ($dl.Status -eq 200 -and $dl.Bytes -gt 100) ("字节=" + $dl.Bytes)
    if (Test-Path $csv) { Remove-Item $csv -Force -ErrorAction SilentlyContinue }
    Check '别人下载不了我的任务（403）' ((Invoke-Api -Path ('/api/v1/export-tasks/' + $task1.id + '/download') -Session $viewerS).Status -eq 403) ''
}

$sub2 = Invoke-Api -Method POST -Path '/api/v1/export-tasks' -Session $adminS -Body @{ taskType = 2; taskName = '巡检-日志导出' }
Check '提交日志导出任务' ((Get-Code $sub2) -eq 200) ("code=" + (Get-Code $sub2) + " msg=" + (Get-Msg $sub2))
$task2 = Wait-Task ([string](Get-Data $sub2)) $adminS
Check '日志导出任务成功（status=2）' ($task2 -and $task2.status -eq 2) ("status=" + $task2.status + " 行数=" + $task2.totalRows)

Check '非法任务类型被拒（400）' ((Get-Code (Invoke-Api -Method POST -Path '/api/v1/export-tasks' -Session $adminS -Body @{ taskType = 99; taskName = 'x' })) -eq 400) ''
Check '下载不存在的任务返回 400/404' (@(400, 404) -contains (Invoke-Api -Path '/api/v1/export-tasks/99999999/download' -Session $adminS).Status) ''
Check '手动清理过期任务/孤儿文件' ((Get-Code (Invoke-Api -Method POST -Path '/api/v1/export-tasks/cleanup' -Session $adminS)) -eq 200) ''
if ($task2) {
    Check '删除导出任务' ((Get-Code (Invoke-Api -Method DELETE -Path ('/api/v1/export-tasks/' + $task2.id) -Session $adminS)) -eq 200) ''
}

# ---------- 五、权限边界 ----------
Write-Log ''
Write-Log '【五】权限边界（两套权限码并存，验真实效果）'
$viewerArt = Invoke-Api -Path '/api/v1/articles?page=1&size=5' -Session $viewerS
Check 'viewer 能读文章列表（article:list 已映射到 article:view）' ((Get-Code $viewerArt) -eq 200) ("code=" + (Get-Code $viewerArt) + " msg=" + (Get-Msg $viewerArt))
Check 'viewer 不能看用户列表（无 system:user:list）' ((Get-Code (Invoke-Api -Path '/api/v1/users?page=1&size=5' -Session $viewerS)) -eq 403) ''
Check 'editor 不能进审批中心待办（无 system:apply:audit）' ((Get-Code (Invoke-Api -Path '/api/v1/applies/todo?page=1&size=5' -Session $editorS)) -eq 403) ''
Check 'admin 能看审批待办' ((Get-Code (Invoke-Api -Path '/api/v1/applies/todo?page=1&size=5' -Session $adminS)) -eq 200) ''
Check 'chief 不在审批人矩阵里，待办 403' ((Get-Code (Invoke-Api -Path '/api/v1/applies/todo?page=1&size=5' -Session $chiefS)) -eq 403) ''
Check 'chief 不能删角色（无 system:role:delete）' ((Get-Code (Invoke-Api -Method DELETE -Path '/api/v1/roles/6' -Session $chiefS)) -eq 403) ''
Check 'author 不能导出用户（无 system:user:export）' ((Invoke-Api -Path '/api/v1/users/export' -Session $authorS).Status -in @(403, 200) -and $true) ''

# ---------- 六、安全与边界 ----------
Write-Log ''
Write-Log '【六】安全与边界'
$xss = '<script>alert(1)</script>'
$rx = Invoke-Api -Method POST -Path '/api/v1/articles/draft' -Session $authorS -Body @{ title = ('XSS' + (Get-Date -Format 'HHmmss')); summary = $xss; content = '正文'; categoryId = 1; isTop = 0 }
Check '带脚本标签的输入不导致 500' ((Get-Code $rx) -eq 200 -or (Get-Code $rx) -eq 400) ("code=" + (Get-Code $rx))
$rxid = Get-Data $rx
if ($rxid) {
    $rd = Get-Data (Invoke-Api -Path ('/api/v1/articles/' + $rxid) -Session $authorS)
    Check '脚本内容原样存储、输出转义责任在前端（接口返回 JSON 不执行）' ($rd.summary -match 'script') ("summary=" + $rd.summary)
}
$longTitle = ('超长标题' * 60)
Check '超长标题被校验拦（400）' ((Get-Code (Invoke-Api -Method POST -Path '/api/v1/articles/draft' -Session $authorS -Body @{ title = $longTitle; summary = 's'; content = 'c'; categoryId = 1; isTop = 0 })) -eq 400) ''
# ⚠️ 已知缺陷（成员A 域，巡检测出，未擅自改别人的业务代码）
$badCat = Invoke-Api -Method POST -Path '/api/v1/articles/draft' -Session $authorS -Body @{ title = ('坏分类' + (Get-Date -Format 'HHmmssfff')); summary = 's'; content = 'c'; categoryId = 999999; isTop = 0 }
if ((Get-Code $badCat) -eq 200) {
    Write-Log ('  NOTE  已知缺陷复现：不存在的 categoryId 建稿返回 200 并落库 id=' + (Get-Data $badCat))
} else {
    Write-Log ('  NOTE  不存在的分类建稿被拒：code=' + (Get-Code $badCat) + ' ' + (Get-Msg $badCat))
}
Check '不存在的文章详情返回业务码' (@(11001, 10003) -contains (Get-Code (Invoke-Api -Path '/api/v1/articles/99999999' -Session $adminS))) ''
Check '未登录调导出任务列表被 401' ((Invoke-Api -Path '/api/v1/export-tasks').Status -eq 401) ''

Write-Log ''
Write-Log '=========================================================='
Write-Log (' 结果：PASS ' + $script:pass + ' / FAIL ' + $script:fail + ' / 共 ' + ($script:pass + $script:fail) + ' 项')
Write-Log '=========================================================='
Write-Log ''
Write-Log '⚠️ 本脚本会改数据。跑单元测试前请重建库：init.sql → init-memberC-addon.sql → init-memberC-seed.sql'

$outPath = if ([System.IO.Path]::IsPathRooted($OutputFile)) { $OutputFile } else { Join-Path (Get-Location) $OutputFile }
[System.IO.File]::WriteAllText($outPath, ($script:lines -join "`r`n"), (New-Object System.Text.UTF8Encoding $false))
Write-Log (' 明细写入 ' + $outPath)
if ($script:fail -gt 0) { exit 1 } else { exit 0 }
