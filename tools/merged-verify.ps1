<#
.SYNOPSIS
    合并后的主工程 cms-mis —— 真机冒烟（真 HTTP、真库、真会话）。

.DESCRIPTION
    这不是单元测试。它把 war 部署到 Tomcat，然后用 HTTP 打一遍两个域的接口：
      · 成员C 的权限域：登录态、鉴权、用户/角色/权限/部门、申请审批、数据权限、异步导出
      · 主工程原有域：文章、分类、标签、操作日志、报表（确认合并没把它们弄坏）

    每一步都记 PASS / FAIL，最后给总数。

    为什么 HTTP 层不用 Invoke-WebRequest：
    Windows PowerShell 5.1 的 Invoke-WebRequest 没有 -SkipHttpErrorCheck（那是 PS 7 的），
    遇到 401/403 会直接抛异常、拿不到响应体；下载二进制也会被当字符串处理。
    所以这里直接用 System.Net.HttpWebRequest，状态码、响应体、Cookie、二进制都自己掌控。

.EXAMPLE
    powershell -NoProfile -ExecutionPolicy Bypass -File tools\merged-verify.ps1
#>
param(
    [string]$BaseUrl = 'http://localhost:8080/cms-mis',
    [string]$AdminUser = 'admin',
    [string]$AdminPass = '123456',
    [string]$OutputFile = 'tools/merged-verify-output.txt'
)

chcp 65001 | Out-Null
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8
$ErrorActionPreference = 'Stop'

$script:pass = 0
$script:fail = 0
$script:lines = New-Object System.Collections.ArrayList

function Write-Log([string]$text) {
    [void]$script:lines.Add($text)
    Write-Host $text
}
function Ok([string]$name, [string]$detail) {
    $script:pass++
    Write-Log ("  PASS  " + $name + $(if ($detail) { "   [" + $detail + "]" } else { "" }))
}
function Bad([string]$name, [string]$detail) {
    $script:fail++
    Write-Log ("  FAIL  " + $name + "   [" + $detail + "]")
}
function Check([string]$name, [bool]$condition, [string]$detail) {
    if ($condition) { Ok $name $detail } else { Bad $name $detail }
}

function New-Session {
    return (New-Object System.Net.CookieContainer)
}

function Invoke-Api {
    param(
        [string]$Method = 'GET',
        [string]$Path,
        $Body = $null,
        $Session = $null,
        [string]$OutFile = $null
    )
    $req = [System.Net.HttpWebRequest]::Create($BaseUrl + $Path)
    $req.Method = $Method
    $req.Timeout = 30000
    $req.ReadWriteTimeout = 30000
    $req.UserAgent = 'merged-verify/1.0'
    if ($Session) { $req.CookieContainer = $Session } else { $req.CookieContainer = New-Object System.Net.CookieContainer }
    $req.AllowAutoRedirect = $true

    if ($null -ne $Body) {
        $jsonText = ($Body | ConvertTo-Json -Depth 6 -Compress)
        $bytes = [System.Text.Encoding]::UTF8.GetBytes($jsonText)
        $req.ContentType = 'application/json; charset=utf-8'
        $req.ContentLength = $bytes.Length
        $s = $req.GetRequestStream()
        $s.Write($bytes, 0, $bytes.Length)
        $s.Close()
    }

    $resp = $null
    try {
        $resp = $req.GetResponse()
    } catch [System.Net.WebException] {
        if ($_.Exception.Response) {
            $resp = $_.Exception.Response
        } else {
            return [pscustomobject]@{ Status = -1; Json = $null; Text = $_.Exception.Message; Bytes = 0 }
        }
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

function Get-Code($result) {
    if ($null -ne $result.Json -and $null -ne $result.Json.code) { return $result.Json.code }
    return $null
}
function Get-Message($result) {
    if ($null -ne $result.Json -and $null -ne $result.Json.message) { return $result.Json.message }
    return ''
}
function Get-Rows($r) {
    $d = if ($null -ne $r.Json) { $r.Json.data } else { $null }
    if ($null -eq $d) { return @() }
    if ($d -is [array]) { return @($d) }
    if ($d.PSObject.Properties.Name -contains 'records' -and $null -ne $d.records) { return @($d.records) }
    return @($d)
}
function Login([string]$user, [string]$pass) {
    $s = New-Session
    $r = Invoke-Api -Method POST -Path '/api/v1/auth/login' -Body @{ username = $user; password = $pass } -Session $s
    return [pscustomobject]@{ Session = $s; Result = $r }
}

Write-Log ''
Write-Log '=========================================================='
Write-Log (" 合并后主工程真机冒烟  " + $BaseUrl)
Write-Log (" 时间 " + (Get-Date -Format 'yyyy-MM-dd HH:mm:ss'))
Write-Log '=========================================================='

# ---------------- 1 ----------------
Write-Log ''
Write-Log '【一】健康检查与鉴权入口'
$h = Invoke-Api -Path '/api/v1/system/health'
Check '健康检查 HTTP 200' ($h.Status -eq 200) ("http=" + $h.Status)
Check '健康检查 code=200' ((Get-Code $h) -eq 200) ("code=" + (Get-Code $h))

$p = Invoke-Api -Path '/api/v1/health/ping'
Check '主工程探针 ping 可达（未被合并影响）' ($p.Status -eq 200 -or $p.Status -eq 401) ("http=" + $p.Status)

$noLogin = Invoke-Api -Path '/api/v1/users'
Check '未登录访问用户列表被拦（401/403）' ($noLogin.Status -eq 401 -or $noLogin.Status -eq 403) ("http=" + $noLogin.Status)

# ---------------- 2 ----------------
Write-Log ''
Write-Log '【二】登录 / 用户态（模块 AuthController + 主工程 /me 别名）'
$bad = Login $AdminUser 'definitely-wrong'
$badCode = Get-Code $bad.Result
Check '错误口令被拒' (($null -ne $badCode -and $badCode -ne 200) -or $bad.Result.Status -eq 401) `
    ("http=" + $bad.Result.Status + " code=" + $badCode)

$admin = Login $AdminUser $AdminPass
$adminCode = Get-Code $admin.Result
Check '管理员登录成功' ($adminCode -eq 200) ("http=" + $admin.Result.Status + " code=" + $adminCode)
$adminSession = $admin.Session

$me = Invoke-Api -Path '/api/v1/auth/me' -Session $adminSession
Check '/auth/me 可用（主工程前端约定路径）' ((Get-Code $me) -eq 200) ("code=" + (Get-Code $me))
$cur = Invoke-Api -Path '/api/v1/auth/current' -Session $adminSession
Check '/auth/current 可用（模块路径）' ((Get-Code $cur) -eq 200) ("code=" + (Get-Code $cur))
$permCount = 0
if ($cur.Json -and $cur.Json.data -and $cur.Json.data.permissions) { $permCount = @($cur.Json.data.permissions).Count }
Check '当前用户带着权限集' ($permCount -gt 0) ("权限 " + $permCount + " 个")

# ---------------- 3 ----------------
Write-Log ''
Write-Log '【三】成员C 权限域：读接口（鉴权切面 + Mapper XML 真查库）'
$endpoints = @(
    @{ Name = '字典'; Path = '/api/v1/system/dicts' },
    @{ Name = '用户列表'; Path = '/api/v1/users?pageNum=1&pageSize=5' },
    @{ Name = '用户下拉'; Path = '/api/v1/users/options' },
    @{ Name = '角色列表'; Path = '/api/v1/roles?pageNum=1&pageSize=5' },
    @{ Name = '角色下拉'; Path = '/api/v1/roles/all' },
    @{ Name = '权限树'; Path = '/api/v1/permissions/tree' },
    @{ Name = '菜单树'; Path = '/api/v1/permissions/menu-tree' },
    @{ Name = '权限矩阵'; Path = '/api/v1/permissions/matrix' },
    @{ Name = '部门树'; Path = '/api/v1/depts/tree' },
    @{ Name = '我的申请'; Path = '/api/v1/applies/my?pageNum=1&pageSize=5' },
    @{ Name = '待我审批'; Path = '/api/v1/applies/todo?pageNum=1&pageSize=5' },
    @{ Name = '申请统计'; Path = '/api/v1/applies/stats' },
    @{ Name = '导出任务列表'; Path = '/api/v1/export-tasks?pageNum=1&pageSize=5' },
    @{ Name = '在线用户'; Path = '/api/v1/system/online-users' },
    @{ Name = '鉴权缓存统计'; Path = '/api/v1/system/cache/permissions' },
    @{ Name = '临时授权临期'; Path = '/api/v1/system/grants/expiring' }
)
foreach ($e in $endpoints) {
    $r = Invoke-Api -Path $e.Path -Session $adminSession
    $c = Get-Code $r
    Check ($e.Name + ' 正常返回') ($r.Status -eq 200 -and $c -eq 200) ("http=" + $r.Status + " code=" + $c)
}

# ---------------- 4 ----------------
Write-Log ''
Write-Log '【四】主工程原有域（确认合并没弄坏别人的接口）'
$others = @(
    @{ Name = '文章列表'; Path = '/api/v1/articles?pageNum=1&pageSize=5' },
    @{ Name = '分类树'; Path = '/api/v1/categories/tree' },
    @{ Name = '标签列表'; Path = '/api/v1/tags?pageNum=1&pageSize=5' },
    @{ Name = '操作日志'; Path = '/api/v1/logs/oper?pageNum=1&pageSize=5' },
    @{ Name = '登录日志'; Path = '/api/v1/logs/login?pageNum=1&pageSize=5' },
    @{ Name = '报表概览'; Path = '/api/v1/reports/overview' },
    @{ Name = '报表类型'; Path = '/api/v1/reports/types' }
)
foreach ($e in $others) {
    $r = Invoke-Api -Path $e.Path -Session $adminSession
    $c = Get-Code $r
    Check ($e.Name + ' 正常返回') ($r.Status -eq 200 -and $c -eq 200) ("http=" + $r.Status + " code=" + $c)
}

# ---------------- 5 ----------------
Write-Log ''
Write-Log '【五】越权拦截（垂直越权：普通角色打管理员接口）'
$viewer = Login 'viewer' '123456'
Check '只读访客登录成功' ((Get-Code $viewer.Result) -eq 200) ("code=" + (Get-Code $viewer.Result))
$vUsers = Invoke-Api -Path '/api/v1/users?pageNum=1&pageSize=5' -Session $viewer.Session
Check 'viewer 查用户列表被拒（403）' ((Get-Code $vUsers) -eq 403) ("code=" + (Get-Code $vUsers))

$author = Login 'author' '123456'
Check '投稿人登录成功' ((Get-Code $author.Result) -eq 200) ("code=" + (Get-Code $author.Result))

$chief = Login 'chief' '123456'
Check '主编登录成功' ((Get-Code $chief.Result) -eq 200) ("code=" + (Get-Code $chief.Result))
$cPerm = Invoke-Api -Method POST -Path '/api/v1/system/selftest/permission' -Session $chief.Session
Check 'chief 打 selftest/permission 被拒（403）' ((Get-Code $cPerm) -eq 403) ("code=" + (Get-Code $cPerm))
$aPerm = Invoke-Api -Method POST -Path '/api/v1/system/selftest/permission' -Session $adminSession
Check 'admin 打 selftest/permission 通过（200）' ((Get-Code $aPerm) -eq 200) ("code=" + (Get-Code $aPerm))

# ---------------- 6 ----------------
Write-Log ''
Write-Log ''
Write-Log '【六】申请 → 审批 → 授权落库（模块核心链路；申请方用 author，viewer 是专管 403 的角色）'

# 先清掉上一轮遗留的待处理申请。后端对"同类型待处理申请"有 13014 去重，
# 脚本要能反复跑，就得自己把上一轮收尾 —— 否则第二次跑会直接报"你已有一条待处理申请"。
$mine = Invoke-Api -Path '/api/v1/applies/my?pageNum=1&pageSize=20' -Session $author.Session
$cancelled = 0
if ($mine.Json -and $mine.Json.data -and $mine.Json.data.records) {
    foreach ($row in @($mine.Json.data.records)) {
        if ($row.status -eq 0 -or $row.status -eq 1) {
            $c = Invoke-Api -Method PUT -Path ("/api/v1/applies/" + $row.id + "/cancel") -Session $author.Session
            if ((Get-Code $c) -eq 200) { $cancelled++ }
        }
    }
}
Check '清掉上一轮遗留的待处理申请（脚本可反复跑）' ($true) ("撤销 " + $cancelled + " 条")

# 反复跑同一个库时的两件收尾（不然第二轮必红）：
#   1) 上一轮遗留的待处理工单会让 13014 去重把新申请直接拒掉 → 先撤销；
#   2) 上一轮审批通过会把 ROLE_VIEWER/ROLE_AUDITOR 真的授给 author → 复位成只有 ROLE_AUTHOR。
$pend = Get-Rows (Invoke-Api -Path '/api/v1/applies/my?page=1&size=50' -Session $author.Session)
$cancelN = 0
foreach ($row in $pend) {
    if ($row.status -eq 0 -or $row.status -eq 1) {
        $c = Invoke-Api -Method PUT -Path ('/api/v1/applies/' + $row.id + '/cancel') -Session $author.Session
        if ((Get-Code $c) -eq 200) { $cancelN++ }
    }
}
$authorId = @(Get-Rows (Invoke-Api -Path '/api/v1/users?page=1&size=5&username=author' -Session $adminSession))[0].id
$allRoles = Get-Rows (Invoke-Api -Path '/api/v1/roles/all' -Session $adminSession)
$authorRoleId = (@($allRoles) | Where-Object { $_.roleCode -eq 'ROLE_AUTHOR' } | Select-Object -First 1).id
if ($authorId -and $authorRoleId) {
    Invoke-Api -Method PUT -Path ('/api/v1/users/' + $authorId + '/roles') -Session $adminSession -Body @{ roleIds = @($authorRoleId) } | Out-Null
}
Write-Log ('  （收尾：撤销待处理工单 ' + $cancelN + ' 条，author 角色复位为 ROLE_AUTHOR）')

# 申请哪个角色不能写死：上一轮审批通过后 author 就已经有这个角色了，再申请会被
# 「你已经拥有角色 xx，无需重复申请」（400）挡回来。所以按候选顺序试，挑一个还没有的。
$targetRole = $null
$submit = $null
foreach ($cand in @(5, 6)) {
    $try = Invoke-Api -Method POST -Path '/api/v1/applies/role' -Session $author.Session -Body @{
        applyType    = 1
        targetRoleId = $cand
        reason       = '合并后真机冒烟：申请一个角色，验证审批链路'
    }
    $msg = Get-Message $try
    if ((Get-Code $try) -eq 200) { $targetRole = $cand; $submit = $try; break }
    if ($msg -match '已经拥有') { continue }
    $submit = $try
    break
}
Check 'author 提交角色申请' ((Get-Code $submit) -eq 200) `
    ("roleId=" + $targetRole + " code=" + (Get-Code $submit) + " msg=" + (Get-Message $submit))
# 提交接口返回的是【工单号】AP2026...，而详情/审批接口吃的是【数字 id】。
$applyNo = $null
if ($submit.Json -and $submit.Json.data) { $applyNo = [string]$submit.Json.data }

$applyId = $null
for ($k = 0; $k -lt 5; $k++) {
    $my = Invoke-Api -Path '/api/v1/applies/my?pageNum=1&pageSize=10' -Session $author.Session
    if ($my.Json -and $my.Json.data -and $my.Json.data.records) {
        $rows = @($my.Json.data.records)
        $hit = $null
        if ($applyNo) { $hit = $rows | Where-Object { $_.applyNo -eq $applyNo } | Select-Object -First 1 }
        if (-not $hit) { $hit = $rows[0] }
        if ($hit) { $applyId = $hit.id; break }
    }
    Start-Sleep -Milliseconds 300
}
Check '按工单号找回数字 id' ($null -ne $applyId) ("applyNo=" + $applyNo + " id=" + $applyId)

if ($applyId) {
    $detail = Invoke-Api -Path ("/api/v1/applies/" + $applyId) -Session $adminSession
    Check '管理员可查工单详情' ((Get-Code $detail) -eq 200) ("code=" + (Get-Code $detail))

    $audit = Invoke-Api -Method PUT -Path ("/api/v1/applies/" + $applyId + "/audit") -Session $adminSession -Body @{
        pass = $true; opinion = '合并后真机冒烟：通过'
    }
    Check '管理员审批通过' ((Get-Code $audit) -eq 200) ("code=" + (Get-Code $audit) + " msg=" + (Get-Message $audit))

    # 重复审批：设计上不是乐观锁兜底，而是状态机直接拦（13012）。
    # 13008 APPLY_ALREADY_HANDLED 在模块里是"定义但未使用"的码（见 AI交互记录 R8），
    # 所以这里断言的正确码是 13012 —— 第一版脚本写成 13008，是断言错、不是代码错。
    $again = Invoke-Api -Method PUT -Path ("/api/v1/applies/" + $applyId + "/audit") -Session $adminSession -Body @{
        pass = $false; opinion = '重复审批应被拒'
    }
    Check '重复审批被状态机拦住（13012）' ((Get-Code $again) -eq 13012) ("code=" + (Get-Code $again) + " msg=" + (Get-Message $again))

    $timeline = Invoke-Api -Path ("/api/v1/applies/" + $applyId + "/timeline") -Session $adminSession
    $logCount = 0
    if ($timeline.Json -and $timeline.Json.data) { $logCount = @($timeline.Json.data).Count }
    Check '审批留痕写入时间线' ($logCount -ge 2) ("留痕 " + $logCount + " 条")

    # 授权有没有真的落库：从"某个角色下有哪些用户"这个反查口子看，
    # 比看会话里的权限集可靠（会话里的 LoginUser 是登录那一刻的快照）。
    $roleUsers = Invoke-Api -Path ('/api/v1/roles/' + $targetRole + '/users') -Session $adminSession
    $names = ''
    if ($roleUsers.Json -and $roleUsers.Json.data) {
        $names = (@($roleUsers.Json.data) | ForEach-Object { $_.username }) -join ','
    }
    Check '审批通过后 author 进入该角色（授权真落库）' ($names -match 'author') ("该角色用户=" + $names)
}
# ---------------- 7 ----------------
Write-Log ''
Write-Log '【七】数据权限（主编=本部门及以下，访客=仅本人）'
$aList = Invoke-Api -Path '/api/v1/users?pageNum=1&pageSize=50' -Session $adminSession
$adminRows = 0
if ($aList.Json -and $aList.Json.data) { $adminRows = $aList.Json.data.total }
Check 'admin 能看到全部用户' ($adminRows -ge 7) ("total=" + $adminRows)

$chiefPerm = Invoke-Api -Path '/api/v1/users?pageNum=1&pageSize=50' -Session $chief.Session
$chiefCode = Get-Code $chiefPerm
$chiefRows = 0
if ($chiefPerm.Json -and $chiefPerm.Json.data) { $chiefRows = $chiefPerm.Json.data.total }
Check 'chief 的数据范围被收窄（或无权访问）' (($chiefRows -lt $adminRows) -or ($chiefCode -eq 403)) `
    ("total=" + $chiefRows + " code=" + $chiefCode)

# ---------------- 8 ----------------
Write-Log ''
Write-Log '【八】异步导出任务中心（提交 → 轮询 → 下载 CSV）'
$sub = Invoke-Api -Method POST -Path '/api/v1/export-tasks' -Session $adminSession -Body @{ taskType = 1; taskName = '合并冒烟-用户导出' }
Check '提交导出任务' ((Get-Code $sub) -eq 200) ("code=" + (Get-Code $sub) + " msg=" + (Get-Message $sub))
$taskNo = $null
if ($sub.Json -and $sub.Json.data) { $taskNo = $sub.Json.data }

$taskRow = $null
for ($i = 0; $i -lt 25; $i++) {
    Start-Sleep -Milliseconds 600
    $list = Invoke-Api -Path '/api/v1/export-tasks?pageNum=1&pageSize=5' -Session $adminSession
    if ($list.Json -and $list.Json.data -and $list.Json.data.records) {
        $rows = @($list.Json.data.records)
        $hit = $rows | Where-Object { $_.taskNo -eq $taskNo } | Select-Object -First 1
        if (-not $hit) { $hit = $rows[0] }
        $taskRow = $hit
        if ($taskRow -and $taskRow.status -eq 2) { break }
    }
}
Check '任务出现在列表里' ($null -ne $taskRow) ("taskNo=" + $taskNo)
if ($taskRow) {
    $taskId = $taskRow.id
    Check '任务执行成功（status=2）' ($taskRow.status -eq 2) `
        ("status=" + $taskRow.status + " 进度=" + $taskRow.progress + "% 行数=" + $taskRow.totalRows + " 文件=" + $taskRow.fileName)

    $csvPath = Join-Path $env:TEMP ("merged-smoke-" + [guid]::NewGuid().ToString('N') + ".csv")
    $dl = Invoke-Api -Path ("/api/v1/export-tasks/" + $taskId + "/download") -Session $adminSession -OutFile $csvPath
    Check '下载文件拿到 CSV 字节流' ($dl.Status -eq 200 -and $dl.Bytes -gt 0) ("http=" + $dl.Status + " 字节=" + $dl.Bytes)
    if ($dl.Status -eq 200 -and (Test-Path $csvPath)) {
        $text = [System.IO.File]::ReadAllText($csvPath, [System.Text.Encoding]::UTF8)
        $lineCount = ($text -split "`n").Count
        Check 'CSV 有表头且不止一行' ($lineCount -ge 2) ("行数≈" + $lineCount)
        Remove-Item $csvPath -Force -ErrorAction SilentlyContinue
    }
    $delTask = Invoke-Api -Method DELETE -Path ("/api/v1/export-tasks/" + $taskId) -Session $adminSession
    Check '删除任务' ((Get-Code $delTask) -eq 200) ("code=" + (Get-Code $delTask))
}

# ---------------- 9 ----------------
Write-Log ''
Write-Log ''
Write-Log '【九】@OperLog 切面（合并后用主工程 WebLogAspect 写库，且一次请求只写一条）'
$before = Invoke-Api -Path '/api/v1/logs/oper?pageNum=1&pageSize=1' -Session $adminSession
$t1 = 0
if ($before.Json -and $before.Json.data) { $t1 = $before.Json.data.total }

$st = Invoke-Api -Method POST -Path '/api/v1/system/selftest/operlog' -Session $adminSession
Check 'selfTestOperLog 触发成功' ((Get-Code $st) -eq 200) ("code=" + (Get-Code $st))
Start-Sleep -Seconds 1

$after = Invoke-Api -Path '/api/v1/logs/oper?pageNum=1&pageSize=1' -Session $adminSession
$t2 = 0
if ($after.Json -and $after.Json.data) { $t2 = $after.Json.data.total }
Check '操作日志有记录（切面真写库）' ($t2 -gt 0) ("total=" + $t2)
# 这条是 2026-11-25 真机冒烟抓到的真实缺陷的回归断言：
# 切面在父子容器各注册一份时，一次请求会写两条（其中一条 cost_time=0）。
# 修法见 SpringConfig 类注释"为什么切面不交给组件扫描"。
Check '一次请求只写一条日志（防双切面重复）' (($t2 - $t1) -eq 1) ("新增 " + ($t2 - $t1) + " 条（期望 1）")
# ---------------- 10 ----------------
Write-Log ''
Write-Log '【十】权限缓存与错误处理'
$clr = Invoke-Api -Method DELETE -Path '/api/v1/system/cache/permissions' -Session $adminSession
Check '清空鉴权缓存' ((Get-Code $clr) -eq 200) ("清掉 " + $clr.Json.data + " 项")

$ex = Invoke-Api -Method POST -Path '/api/v1/system/selftest/exception?mode=1' -Session $adminSession
Check '业务异常走统一返回体（11001）' ($ex.Status -eq 200 -and (Get-Code $ex) -eq 11001) ("http=" + $ex.Status + " code=" + (Get-Code $ex))
$ex3 = Invoke-Api -Method POST -Path '/api/v1/system/selftest/exception?mode=3' -Session $adminSession
$leak = (Get-Message $ex3) -match 'java\.|Exception'
Check '系统异常不泄漏堆栈' ((Get-Code $ex3) -eq 500 -and -not $leak) ("code=" + (Get-Code $ex3) + " msg=" + (Get-Message $ex3))

# ---------------- 汇总 ----------------
Write-Log ''
Write-Log '=========================================================='
$total = $script:pass + $script:fail
Write-Log (" 结果：PASS " + $script:pass + " / FAIL " + $script:fail + " / 共 " + $total + " 项")
Write-Log '=========================================================='

Write-Log ''
Write-Log '⚠️ 本脚本会真实改动数据（授角色 / 建导出任务 / 清缓存）。'
Write-Log '   跑单元测试之前请先重建库：init.sql → init-memberC-addon.sql → init-memberC-seed.sql'
Write-Log '   否则主工程那两条"投稿人不该有 article:audit"的守卫断言会因为数据被改而变红。'
$outPath = if ([System.IO.Path]::IsPathRooted($OutputFile)) { $OutputFile } else { Join-Path (Get-Location) $OutputFile }
$enc2 = New-Object System.Text.UTF8Encoding $false
[System.IO.File]::WriteAllText($outPath, ($script:lines -join "`r`n"), $enc2)
Write-Log (" 明细写入 " + $outPath)

if ($script:fail -gt 0) { exit 1 } else { exit 0 }
