#Requires -Version 5.1
<#
.SYNOPSIS
    四域合并后的整机自检：接口 / SPA 深链 / B 原生控制台 / 权限矩阵。

.DESCRIPTION
    合并（A 文章 + B 分类标签 + C 用户权限审批导出 + D 日志报表审计检索）之后，
    "能 build" 不等于 "能跑"。这个脚本一次跑完四件事，任何一项失败都以非 0 退出：

      1) 接口：admin 登录后打 21 个端点，逐个要求 code=200（判断依据是 Result.code，不是 HTTP 状态码）
      2) 深链：18 条前端路由模拟 F5（后端 SpringMvcConfig.addViewControllers 的 fallback），
         要求 200 且响应体是应用外壳（含 <div id="app">），不能是 Tomcat 的 404 页
      3) B 原生控制台：<ctx>/console-b/ 下的 8 个静态文件可访问，且未登录时接口是 401
         （它没有登录页，靠与 SPA 共用的 Session）
      4) 权限矩阵：editor / chief / author 三个真实种子账号，
         验证"该 200 的 200、该 403 的 403"——前端隐藏按钮只是体验，拦截在后端切面上

.PARAMETER BaseUrl
    部署地址，默认 http://127.0.0.1:8080/cms-mis

.PARAMETER Password
    种子账号统一口令，默认 123456

.EXAMPLE
    powershell -NoProfile -ExecutionPolicy Bypass -File tools/verify-merged-all.ps1
#>
[CmdletBinding()]
param(
    [string]$BaseUrl = 'http://127.0.0.1:8080/cms-mis',
    [string]$Password = '123456'
)

$ErrorActionPreference = 'Stop'
$script:fail = 0
$script:pass = 0

function Write-Result {
    param([bool]$Ok, [string]$Name, [string]$Detail = '')
    if ($Ok) { $script:pass++; $flag = 'PASS' } else { $script:fail++; $flag = 'FAIL' }
    Write-Host ('  [{0}] {1,-28} {2}' -f $flag, $Name, $Detail)
}

# ---------------- 登录：鉴权走 Session（JSESSIONID），不是 token ----------------
function New-Session {
    param([string]$User)
    $sess = New-Object Microsoft.PowerShell.Commands.WebRequestSession
    $body = [Text.Encoding]::UTF8.GetBytes((@{ username = $User; password = $Password } | ConvertTo-Json))
    $r = Invoke-RestMethod -Method Post -Uri "$BaseUrl/api/v1/auth/login" `
        -ContentType 'application/json; charset=utf-8' -Body $body -WebSession $sess -TimeoutSec 30
    return [pscustomobject]@{ Session = $sess; Login = $r }
}

# ---------------- 统一调用：把 403/500 也变成结构化结果 ----------------
function Invoke-Api {
    param($Session, [string]$Method, [string]$Path, $Body)
    $req = @{
        Method     = $Method
        Uri        = ($BaseUrl + $Path)
        WebSession = $Session
        TimeoutSec = 40
    }
    if ($null -ne $Body) {
        $req.ContentType = 'application/json; charset=utf-8'
        $req.Body = [Text.Encoding]::UTF8.GetBytes(($Body | ConvertTo-Json -Depth 5))
    }
    try {
        $r = Invoke-RestMethod @req
        return [pscustomobject]@{ Http = 200; Code = $r.code; Message = $r.message; Data = $r.data }
    }
    catch {
        $http = 0
        $json = $null
        if ($_.Exception.Response) {
            $http = [int]$_.Exception.Response.StatusCode
            try {
                $sr = New-Object System.IO.StreamReader($_.Exception.Response.GetResponseStream())
                $json = $sr.ReadToEnd() | ConvertFrom-Json
            }
            catch { }
        }
        return [pscustomobject]@{
            Http    = $http
            Code    = if ($json) { $json.code } else { -1 }
            Message = if ($json) { $json.message } else { $_.Exception.Message }
            Data    = $null
        }
    }
}

Write-Host ''
Write-Host '=== 0. 登录 ===' -ForegroundColor Cyan
$admin = New-Session -User 'admin'
Write-Result ($admin.Login.code -eq 200) 'admin 登录' ('code=' + $admin.Login.code +
    ' 权限=' + @($admin.Login.data.permissions).Count + ' 超管=' + $admin.Login.data.superAdmin)

# ---------------- 1. 接口：四个业务域 ----------------
Write-Host ''
Write-Host '=== 1. 接口（21 个端点，要求 Result.code=200） ===' -ForegroundColor Cyan
$endpoints = @(
    @{ n = 'A 文章分页'; p = '/api/v1/articles?page=1&size=5' },
    @{ n = 'A 文章详情'; p = '/api/v1/articles/1' },
    @{ n = 'B 分类树'; p = '/api/v1/categories/tree' },
    @{ n = 'B 分类分页'; p = '/api/v1/categories?page=1&size=5' },
    @{ n = 'B 标签分页'; p = '/api/v1/tags?page=1&size=5' },
    @{ n = 'B 文章标签'; p = '/api/v1/tags/articles/1' },
    @{ n = 'B 分类待审批'; p = '/api/v1/category-audits/pending?page=1&size=5' },
    @{ n = 'B 分类审批历史'; p = '/api/v1/category-audits/history?page=1&size=5' },
    @{ n = 'C 用户分页'; p = '/api/v1/users?page=1&size=5' },
    @{ n = 'C 角色分页'; p = '/api/v1/roles?page=1&size=5' },
    @{ n = 'C 权限树'; p = '/api/v1/permissions/tree' },
    @{ n = 'C 部门树'; p = '/api/v1/depts/tree' },
    @{ n = 'C 审批待办'; p = '/api/v1/applies/todo?page=1&size=5' },
    @{ n = 'C 导出任务'; p = '/api/v1/export-tasks?page=1&size=5' },
    @{ n = 'C 系统字典'; p = '/api/v1/system/dicts' },
    @{ n = 'D 操作日志'; p = '/api/v1/logs/oper?page=1&size=5' },
    @{ n = 'D 登录日志'; p = '/api/v1/logs/login?page=1&size=5' },
    @{ n = 'D 日志统计'; p = '/api/v1/logs/stats' },
    @{ n = 'D 报表概览'; p = '/api/v1/reports/overview' },
    @{ n = 'D 审计告警'; p = '/api/v1/audit/alert?page=1&size=5' },
    @{ n = 'D 全文检索'; p = '/api/v1/search/article?keyword=Spring&page=1&size=5' }
)
foreach ($e in $endpoints) {
    $r = Invoke-Api -Session $admin.Session -Method 'Get' -Path $e.p
    Write-Result ($r.Code -eq 200) $e.n ('code=' + $r.Code + ' ' + $r.Message)
}

# ---------------- 2. SPA 深链 ----------------
Write-Host ''
Write-Host '=== 2. SPA 深链（18 条，要求 200 且是应用外壳） ===' -ForegroundColor Cyan
$routes = @(
    '/articles/list', '/articles/mine', '/articles/audit', '/articles/detail/1',
    '/categories', '/tags', '/search', '/users', '/roles', '/permissions', '/depts',
    '/approvals', '/export-tasks', '/logs/login', '/logs/oper', '/audit/alerts',
    '/reports', '/profile'
)
foreach ($route in $routes) {
    $ok = $false
    $detail = ''
    try {
        $resp = Invoke-WebRequest ($BaseUrl + $route) -UseBasicParsing -TimeoutSec 15
        $ok = ($resp.StatusCode -eq 200) -and ($resp.Content -match '<div id="app">')
        $detail = 'HTTP ' + $resp.StatusCode
    }
    catch {
        $detail = $_.Exception.Message
    }
    Write-Result $ok $route $detail
}

# ---------------- 3. 成员B 原生控制台 ----------------
Write-Host ''
Write-Host '=== 3. 成员B 原生控制台（<ctx>/console-b/，静态页 + 已适配的接口层） ===' -ForegroundColor Cyan
<#
    控制台是原生 HTML/JS（不是 Vue 页面），由 maven-war-plugin 的 webResources 打进
    <ctx>/console-b/。它能跑起来依赖两件事，这里各验一条：
      1) SpringMvcConfig 里注册了 /console-b/** 的静态资源映射（DispatcherServlet 挂在 /，
         不注册就 404 —— 与当年 /assets/** 丢映射是同一个坑）；
      2) 它的 static/js/api.js 请求路径已适配到 /api/v1/**，且鉴权共用 Session。
#>
$consoleFiles = @(
    '/console-b/index.html',
    '/console-b/static/css/style.css',
    '/console-b/static/js/api.js',
    '/console-b/static/js/app.js',
    '/console-b/static/js/views/category.js',
    '/console-b/static/js/views/tag.js',
    '/console-b/static/js/views/audit.js',
    '/console-b/static/js/views/article.js'
)
foreach ($f in $consoleFiles) {
    $ok = $false
    $detail = ''
    try {
        $resp = Invoke-WebRequest ($BaseUrl + $f) -UseBasicParsing -TimeoutSec 15
        $ok = ($resp.StatusCode -eq 200) -and ($resp.RawContentLength -gt 100)
        $detail = 'HTTP ' + $resp.StatusCode + ' ' + $resp.RawContentLength + 'B'
    }
    catch { $detail = $_.Exception.Message }
    Write-Result $ok $f $detail
}

# 未登录时必须 401（说明控制台没有自己的登录页，靠同一 Session）
$anon = 0
try {
    $r = Invoke-WebRequest ($BaseUrl + '/api/v1/categories/tree') -UseBasicParsing -TimeoutSec 15
    $anon = $r.StatusCode
}
catch { $anon = [int]$_.Exception.Response.StatusCode }
Write-Result ($anon -eq 401) '控制台未登录访问' ('HTTP ' + $anon)

# ---------------- 4. 权限矩阵 ----------------
Write-Host ''
Write-Host '=== 4. 权限矩阵（后端切面拦截，前端只管隐藏按钮） ===' -ForegroundColor Cyan
<#
    探测用的都是"不落库"的请求，避免在自检里留下垃圾数据：
      · 写操作一律打一个不存在的 id（999999）。PermissionAspect 在方法调用之前就拦，
        所以没有权限时先得到 403；有权限时才会进 Service 并回业务错误码（12001 分类不存在）。
      · 这样既区分得出 200/403，又不会真的建出一条分类再回头清理。
#>
$matrix = @(
    # create：期望值 'ok' 表示"不是 403"（= 有 manage 权限，随后会因分类不存在而报 12001）
    @{ user = 'editor'; expect = @{ tree = 200; create = 'ok'; status = 403; audit = 403; users = 403 } },
    @{ user = 'chief'; expect = @{ tree = 200; create = 403; status = 403; audit = 403; users = 403 } },
    @{ user = 'author'; expect = @{ tree = 200; create = 403; status = 403; audit = 403; users = 403 } }
)
foreach ($m in $matrix) {
    $s = New-Session -User $m.user
    Write-Result ($s.Login.code -eq 200) ($m.user + ' 登录') ('code=' + $s.Login.code)

    $tree = Invoke-Api -Session $s.Session -Method 'Get' -Path '/api/v1/categories/tree'
    Write-Result ($tree.Code -eq $m.expect.tree) ($m.user + ' 读分类树') ('code=' + $tree.Code)

    $edit = Invoke-Api -Session $s.Session -Method 'Put' -Path '/api/v1/categories/999999' `
        -Body @{ categoryName = 'perm-probe'; sortNo = 0 }
    if ($m.expect.create -eq 'ok') {
        $passEdit = ($edit.Http -ne 403)
        $detail = 'HTTP ' + $edit.Http + ' code=' + $edit.Code
    }
    else {
        $passEdit = ($edit.Http -eq 403)
        $detail = 'HTTP ' + $edit.Http
    }
    Write-Result $passEdit ($m.user + ' 改分类(manage)') $detail

    $status = Invoke-Api -Session $s.Session -Method 'Post' -Path '/api/v1/categories/status' `
        -Body @{ id = 999999; changeType = 3 }
    Write-Result ($status.Http -eq $m.expect.status) ($m.user + ' 提交启停') ('HTTP ' + $status.Http)

    $audit = Invoke-Api -Session $s.Session -Method 'Get' -Path '/api/v1/category-audits/pending?page=1&size=5'
    Write-Result ($audit.Code -eq $m.expect.audit) ($m.user + ' 分类审批') ('code=' + $audit.Code)

    $users = Invoke-Api -Session $s.Session -Method 'Get' -Path '/api/v1/users?page=1&size=5'
    Write-Result ($users.Code -eq $m.expect.users) ($m.user + ' 用户列表') ('code=' + $users.Code)
}

# ---------------- 汇总 ----------------
Write-Host ''
Write-Host ('=== 汇总：PASS ' + $script:pass + ' / FAIL ' + $script:fail + ' ===') -ForegroundColor Cyan
if ($script:fail -gt 0) {
    Write-Host '存在失败项，见上面 [FAIL] 行。' -ForegroundColor Red
    exit 1
}
Write-Host '全部通过。' -ForegroundColor Green
exit 0
