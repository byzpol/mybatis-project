<#
.SYNOPSIS
    合并后主工程 · 权限域功能巡检：用户 / 角色 / 权限 / 部门 CRUD + 申请审批全链路。

.DESCRIPTION
    merged-verify.ps1 回答"能不能跑"（60 项）；本脚本回答"每个功能点是不是真能用"，
    重点在写操作、状态机、边界与权限即时生效。

    ⚠️ 会大量改数据。跑完请重建库：init.sql → init-memberC-addon.sql → init-memberC-seed.sql
#>
param(
    [string]$BaseUrl = 'http://localhost:8080/cms-mis',
    [string]$OutputFile = 'tools/merged-functional-perm-output.txt',
    [switch]$SkipSlow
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
    param([string]$Method = 'GET', [string]$Path, $Body = $null, $Session = $null,
        [string]$RawBody = $null, [string]$ContentType = 'application/json; charset=utf-8',
        [string]$OutFile = $null)
    $req = [System.Net.HttpWebRequest]::Create($BaseUrl + $Path)
    $req.Method = $Method
    $req.Timeout = 30000
    $req.ReadWriteTimeout = 30000
    $req.UserAgent = 'merged-functional/1.0'
    $req.CookieContainer = if ($Session) { $Session } else { New-Object System.Net.CookieContainer }
    $sendText = $null
    if ($null -ne $Body) { $sendText = ($Body | ConvertTo-Json -Depth 8 -Compress) } elseif ($RawBody) { $sendText = $RawBody }
    if ($null -ne $sendText) {
        $b = [System.Text.Encoding]::UTF8.GetBytes($sendText)
        $req.ContentType = $ContentType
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
    # 先判数组：PS 5.1 对数组做成员枚举（$arr.records）会得到空数组而不是 $null，
    # 若先判 records，会把"data 直接是数组"的接口误判成空结果。
    if ($d -is [array]) { return @($d) }
    if ($d.PSObject.Properties.Name -contains 'records' -and $null -ne $d.records) { return @($d.records) }
    return @($d)
}
function Login([string]$u, [string]$p) {
    $s = New-Session
    $r = Invoke-Api -Method POST -Path '/api/v1/auth/login' -Body @{ username = $u; password = $p } -Session $s
    return [pscustomobject]@{ Session = $s; Result = $r }
}
function Alpha { $a = 'ABCDEFGHIJKLMNOPQRSTUVWXYZ'; $x = ''; for ($i = 0; $i -lt 3; $i++) { $x += $a[(Get-Random -Maximum 26)] }; return $x }
function Find-Id($rows, [string]$field, [string]$value) { foreach ($x in $rows) { if ($x.$field -eq $value) { return $x.id } }; return $null }
function Clear-PendingApplies($session, [string]$who) {
    $rows = Get-Rows (Invoke-Api -Path '/api/v1/applies/my?page=1&size=50' -Session $session)
    $n = 0
    foreach ($row in $rows) {
        if ($row.status -eq 0 -or $row.status -eq 1) {
            $c = Invoke-Api -Method PUT -Path ('/api/v1/applies/' + $row.id + '/cancel') -Session $session
            if ((Get-Code $c) -eq 200) { $n++ }
        }
    }
    if ($n -gt 0) { Write-Log ('  （清理 ' + $who + ' 遗留的待处理工单 ' + $n + ' 条）') }
}

function Apply-Id([string]$no, $session) {
    for ($k = 0; $k -lt 5; $k++) {
        $hit = Find-Id (Get-Rows (Invoke-Api -Path '/api/v1/applies/my?page=1&size=20' -Session $session)) 'applyNo' $no
        if ($hit) { return $hit }
        Start-Sleep -Milliseconds 250
    }
    return $null
}

Write-Log ''
Write-Log '=========================================================='
Write-Log (' 权限域功能巡检  ' + $BaseUrl)
Write-Log (' 时间 ' + (Get-Date -Format 'yyyy-MM-dd HH:mm:ss'))
Write-Log '=========================================================='

$admin = Login 'admin' '123456'
$adminS = $admin.Session
Check '管理员登录' ((Get-Code $admin.Result) -eq 200) ("code=" + (Get-Code $admin.Result))
if ((Get-Code $admin.Result) -ne 200) { Write-Log '登录失败，无法继续'; exit 1 }

$alpha = Alpha
$newUser = 'qa' + $alpha.ToLower()
$newPwd = 'Qm7#vLp2Rt9'
$pwd2 = 'Zr4$wKs8Mn2'

# ---------- 一、用户 ----------
Write-Log ''
Write-Log '【一】用户管理（建号 / 校验 / 改 / 停用 / 改密 / 授权 / 删除 / 墓碑重建）'
$r = Invoke-Api -Method POST -Path '/api/v1/users' -Session $adminS -Body @{
    username = $newUser; password = $newPwd; nickname = '巡检账号'; phone = '13900000001'
    email = ($newUser + '@qa.local'); deptId = 101; status = 1; roleIds = @(5)
}
Check '建号成功' ((Get-Code $r) -eq 200) ("code=" + (Get-Code $r) + " msg=" + (Get-Msg $r))
$uid = Find-Id (Get-Rows (Invoke-Api -Path ('/api/v1/users?page=1&size=50&username=' + $newUser) -Session $adminS)) 'username' $newUser
Check '新账号能在列表里查到' ($null -ne $uid) ("id=" + $uid)

Check '同名账号被拒（13002）' ((Get-Code (Invoke-Api -Method POST -Path '/api/v1/users' -Session $adminS -Body @{ username = $newUser; password = $newPwd; nickname = '重复'; status = 1 })) -eq 13002) ''
$wk = Invoke-Api -Method POST -Path '/api/v1/users' -Session $adminS -Body @{ username = ('wk' + $alpha.ToLower()); password = 'P@ssw0rd2026'; nickname = '弱口令'; status = 1 }
Check '弱口令被拒（13026，含 leet 变形识破）' ((Get-Code $wk) -eq 13026) ("code=" + (Get-Code $wk) + " msg=" + (Get-Msg $wk))
Check '用户名太短被参数校验拦（400）' ((Get-Code (Invoke-Api -Method POST -Path '/api/v1/users' -Session $adminS -Body @{ username = 'a'; password = $newPwd; nickname = 'x'; status = 1 })) -eq 400) ''

if ($uid) {
    Check '改资料成功' ((Get-Code (Invoke-Api -Method PUT -Path ('/api/v1/users/' + $uid) -Session $adminS -Body @{ nickname = '巡检账号改'; phone = '13900000002'; email = ($newUser + '@qa2.local'); deptId = 102; status = 1 })) -eq 200) ''
    $d = Get-Data (Invoke-Api -Path ('/api/v1/users/' + $uid) -Session $adminS)
    Check '改后的昵称查得到' ($d.nickname -eq '巡检账号改') ("nickname=" + $d.nickname)

    Check '停用账号' ((Get-Code (Invoke-Api -Method PUT -Path ('/api/v1/users/' + $uid + '/status') -Session $adminS -Body @{ status = 0 })) -eq 200) ''
    Check '停用后登录被拒（13004）' ((Get-Code (Login $newUser $newPwd).Result) -eq 13004) ''
    Check '重新启用账号' ((Get-Code (Invoke-Api -Method PUT -Path ('/api/v1/users/' + $uid + '/status') -Session $adminS -Body @{ status = 1 })) -eq 200) ''

    Check '管理员重置口令' ((Get-Code (Invoke-Api -Method PUT -Path ('/api/v1/users/' + $uid + '/password') -Session $adminS -Body @{ newPassword = $pwd2 })) -eq 200) ''
    Check '新口令能登录' ((Get-Code (Login $newUser $pwd2).Result) -eq 200) ''

    Check '分配两个角色' ((Get-Code (Invoke-Api -Method PUT -Path ('/api/v1/users/' + $uid + '/roles') -Session $adminS -Body @{ roleIds = @(5, 6) })) -eq 200) ''
    Check '用户角色关系数量正确' ((Get-Rows (Invoke-Api -Path ('/api/v1/users/' + $uid + '/roles') -Session $adminS)).Count -eq 2) ''

    Check '删除用户（逻辑删除）' ((Get-Code (Invoke-Api -Method DELETE -Path ('/api/v1/users/' + $uid) -Session $adminS)) -eq 200) ''
    Check '删除后列表里查不到' ((Get-Rows (Invoke-Api -Path ('/api/v1/users?page=1&size=50&username=' + $newUser) -Session $adminS)).Count -eq 0) ''

    $r = Invoke-Api -Method POST -Path '/api/v1/users' -Session $adminS -Body @{ username = $newUser; password = $newPwd; nickname = '巡检账号二期'; status = 1; deptId = 101 }
    Check '删除后同名重建成功（墓碑改名生效）' ((Get-Code $r) -eq 200) ("code=" + (Get-Code $r) + " msg=" + (Get-Msg $r))
    $uid2 = Find-Id (Get-Rows (Invoke-Api -Path ('/api/v1/users?page=1&size=50&username=' + $newUser) -Session $adminS)) 'username' $newUser
    if ($uid2) {
        Check '同一用户名再删一次也成功' ((Get-Code (Invoke-Api -Method DELETE -Path ('/api/v1/users/' + $uid2) -Session $adminS)) -eq 200) ''
    } else { Bad '同一用户名再删一次' '第二步没查到新账号' }
}

# 每一行都整体用括号包起来：PS 里 @('a', 'b' + ',' + 'c') 会先把前面的元素当数组，
# 再往后 `+` 就变成数组合并，一行被拆成好几行（真机上服务端看到 14 行就是这么来的）。
$csv = @(
    'username,password,nickname,deptId,roleIds,status',
    (('i' + $alpha.ToLower() + 'a') + ',' + $newPwd + ',导入一号,101,,1'),
    (('i' + $alpha.ToLower() + 'b') + ',' + $newPwd + ',导入二号,102,5,1'),
    ('admin,' + $newPwd + ',与已有账号重名,,,'),
    (',' + $newPwd + ',缺用户名,,,')
)
$r = Invoke-Api -Method POST -Path '/api/v1/users/import' -Session $adminS -RawBody ($csv -join "`r`n") -ContentType 'text/csv; charset=utf-8'
$imp = Get-Data $r
Check '批量导入接口可用' ((Get-Code $r) -eq 200) ("code=" + (Get-Code $r) + " msg=" + (Get-Msg $r))
if ($imp) {
    Check '导入成功 2 条' ($imp.success -eq 2) ("success=" + $imp.success + " failed=" + $imp.failed + " total=" + $imp.total)
    Check '导入失败 2 条（重名 + 缺字段）' ($imp.failed -eq 2) ("failed=" + $imp.failed)
    $reasons = if ($imp.errors) { (@($imp.errors) | ForEach-Object { ('第' + $_.line + '行:' + $_.reason) }) -join ' | ' } else { '' }
    Check '失败原因带行号' ($reasons -match '第') ("原因=" + $reasons)
}

$tmpCsv = Join-Path $env:TEMP ('qa-users-' + $alpha + '.csv')
$r = Invoke-Api -Path '/api/v1/users/export' -Session $adminS -OutFile $tmpCsv
Check '导出用户 CSV 可下载' ($r.Status -eq 200 -and $r.Bytes -gt 100) ("http=" + $r.Status + " 字节=" + $r.Bytes)
if (Test-Path $tmpCsv) {
    $csvOut = [System.IO.File]::ReadAllText($tmpCsv, [System.Text.Encoding]::UTF8)
    Check '导出 CSV 有中文表头' ($csvOut -match '用户名') ("首行=" + (($csvOut -split "`n")[0]).Trim())
    Remove-Item $tmpCsv -Force -ErrorAction SilentlyContinue
}

# ---------- 二、角色 ----------
Write-Log ''
Write-Log '【二】角色管理（建 / 重码 / 改 / 停用 / 授权 / 数据范围 / 删除保护 / 墓碑重建）'
$roleCode = 'ROLE_QA' + $alpha
$r = Invoke-Api -Method POST -Path '/api/v1/roles' -Session $adminS -Body @{
    roleCode = $roleCode; roleName = '巡检角色'; description = '功能巡检用'; dataScope = 5; sort = 90; status = 1
}
Check '建角色成功' ((Get-Code $r) -eq 200) ("roleCode=" + $roleCode + " code=" + (Get-Code $r) + " msg=" + (Get-Msg $r))
$rid = Find-Id (Get-Rows (Invoke-Api -Path '/api/v1/roles?page=1&size=100' -Session $adminS)) 'roleCode' $roleCode
Check '新角色能查到' ($null -ne $rid) ("id=" + $rid)
Check '角色编码重复被拒（10004）' ((Get-Code (Invoke-Api -Method POST -Path '/api/v1/roles' -Session $adminS -Body @{ roleCode = $roleCode; roleName = '重复编码'; status = 1 })) -eq 10004) ''

if ($rid) {
    Check '改角色成功' ((Get-Code (Invoke-Api -Method PUT -Path ('/api/v1/roles/' + $rid) -Session $adminS -Body @{ roleCode = $roleCode; roleName = '巡检角色改名'; description = '改过'; dataScope = 5; sort = 91; status = 1 })) -eq 200) ''

    $rows = Get-Rows (Invoke-Api -Path '/api/v1/permissions?page=1&size=500' -Session $adminS)
    $permIds = @()
    foreach ($c in @('system:dept:list', 'system:role:list')) { $id = Find-Id $rows 'permissionCode' $c; if ($id) { $permIds += $id } }
    Check '取到目标权限点 id' ($permIds.Count -eq 2) ("ids=" + ($permIds -join ',') + " 权限总数=" + $rows.Count)
    if ($permIds.Count -eq 2) {
        Check '给角色分配权限' ((Get-Code (Invoke-Api -Method PUT -Path ('/api/v1/roles/' + $rid + '/permissions') -Session $adminS -Body @{ permissionIds = $permIds })) -eq 200) ''
        Check '角色权限回读一致' ((Get-Rows (Invoke-Api -Path ('/api/v1/roles/' + $rid + '/permissions') -Session $adminS)).Count -eq 2) ''
    }
    Check '设置数据范围（本部门）' ((Get-Code (Invoke-Api -Method PUT -Path ('/api/v1/roles/' + $rid + '/data-scope') -Session $adminS -Body @{ dataScope = 3 })) -eq 200) ''
    Check '停用角色' ((Get-Code (Invoke-Api -Method PUT -Path ('/api/v1/roles/' + $rid + '/status') -Session $adminS -Body @{ status = 0 })) -eq 200) ''
    Check '角色下用户列表可查' ((Get-Code (Invoke-Api -Path ('/api/v1/roles/' + $rid + '/users') -Session $adminS)) -eq 200) ''

    Check '删除未被使用的角色' ((Get-Code (Invoke-Api -Method DELETE -Path ('/api/v1/roles/' + $rid) -Session $adminS)) -eq 200) ''
    $r = Invoke-Api -Method POST -Path '/api/v1/roles' -Session $adminS -Body @{ roleCode = $roleCode; roleName = '巡检角色重建'; dataScope = 5; sort = 92; status = 1 }
    Check '删除后同编码重建成功（墓碑改名）' ((Get-Code $r) -eq 200) ("code=" + (Get-Code $r) + " msg=" + (Get-Msg $r))
    $rid2 = Find-Id (Get-Rows (Invoke-Api -Path '/api/v1/roles?page=1&size=100' -Session $adminS)) 'roleCode' $roleCode
    if ($rid2) { Invoke-Api -Method DELETE -Path ('/api/v1/roles/' + $rid2) -Session $adminS | Out-Null }
}
Check '内置超管角色不可删（13021）' ((Get-Code (Invoke-Api -Method DELETE -Path '/api/v1/roles/4' -Session $adminS)) -eq 13021) ''
Check '有用户在用的角色不可删（13006）' ((Get-Code (Invoke-Api -Method DELETE -Path '/api/v1/roles/1' -Session $adminS)) -eq 13006) ''

# ---------- 三、权限 ----------
Write-Log ''
Write-Log '【三】权限管理（建菜单 / 建子项 / 删父被拦 / 逐级删 / 矩阵）'
$pCode1 = 'qa:menu' + $alpha.ToLower()
$pCode2 = 'qa:btn' + $alpha.ToLower()
$r = Invoke-Api -Method POST -Path '/api/v1/permissions' -Session $adminS -Body @{
    permissionCode = $pCode1; permissionName = '巡检菜单'; permType = 1; parentId = 0; path = '/qa'; sort = 95; status = 1
}
Check '建菜单级权限' ((Get-Code $r) -eq 200) ("code=" + (Get-Code $r) + " msg=" + (Get-Msg $r))
$pid1 = Find-Id (Get-Rows (Invoke-Api -Path '/api/v1/permissions?page=1&size=500' -Session $adminS)) 'permissionCode' $pCode1
Check '新权限点能查到' ($null -ne $pid1) ("id=" + $pid1)
$pid2 = $null
if ($pid1) {
    $r = Invoke-Api -Method POST -Path '/api/v1/permissions' -Session $adminS -Body @{
        permissionCode = $pCode2; permissionName = '巡检按钮'; permType = 2; parentId = $pid1; path = '/api/v1/qa'; httpMethod = 'POST'; sort = 96; status = 1
    }
    Check '建子权限（按钮级）' ((Get-Code $r) -eq 200) ("code=" + (Get-Code $r) + " msg=" + (Get-Msg $r))
    $pid2 = Find-Id (Get-Rows (Invoke-Api -Path '/api/v1/permissions?page=1&size=500' -Session $adminS)) 'permissionCode' $pCode2
    Check '子权限点能查到' ($null -ne $pid2) ("id=" + $pid2)
    Check '父权限有子项时不可删（13020）' ((Get-Code (Invoke-Api -Method DELETE -Path ('/api/v1/permissions/' + $pid1) -Session $adminS)) -eq 13020) ''
    if ($pid2) { Check '先删子权限' ((Get-Code (Invoke-Api -Method DELETE -Path ('/api/v1/permissions/' + $pid2) -Session $adminS)) -eq 200) '' }
    Check '再删父权限' ((Get-Code (Invoke-Api -Method DELETE -Path ('/api/v1/permissions/' + $pid1) -Session $adminS)) -eq 200) ''
}
$mx = Get-Data (Invoke-Api -Path '/api/v1/permissions/matrix' -Session $adminS)
$mRoles = if ($mx -and $mx.roles) { @($mx.roles).Count } else { 0 }
$mPerms = if ($mx -and $mx.permissions) { @($mx.permissions).Count } else { 0 }
Check '权限矩阵返回角色 × 权限' ($mRoles -ge 4 -and $mPerms -ge 10) ("角色 " + $mRoles + " / 权限 " + $mPerms)

# ---------- 四、部门 ----------
Write-Log ''
Write-Log '【四】部门管理（建父子 / 重名 / 删除保护 / 树）'
$deptName = '巡检部' + $alpha
$r = Invoke-Api -Method POST -Path '/api/v1/depts' -Session $adminS -Body @{ parentId = 0; deptName = $deptName; orderNum = 90; leader = '巡检'; status = 1 }
Check '建一级部门' ((Get-Code $r) -eq 200) ("code=" + (Get-Code $r) + " msg=" + (Get-Msg $r))
$did1 = Get-Data $r
if (-not $did1 -or $did1 -is [bool]) { $did1 = Find-Id (Get-Rows (Invoke-Api -Path '/api/v1/depts?page=1&size=100' -Session $adminS)) 'deptName' $deptName }
Check '新部门能查到' ($null -ne $did1) ("id=" + $did1)
$did2 = $null
if ($did1) {
    $childName = '巡检子部' + $alpha
    $r = Invoke-Api -Method POST -Path '/api/v1/depts' -Session $adminS -Body @{ parentId = $did1; deptName = $childName; orderNum = 91; status = 1 }
    Check '建子部门' ((Get-Code $r) -eq 200) ("code=" + (Get-Code $r) + " msg=" + (Get-Msg $r))
    $did2 = Get-Data $r
    if (-not $did2 -or $did2 -is [bool]) { $did2 = Find-Id (Get-Rows (Invoke-Api -Path '/api/v1/depts?page=1&size=100' -Session $adminS)) 'deptName' $childName }
    Check '子部门能查到' ($null -ne $did2) ("id=" + $did2)
    Check '同级重名被拒（13018）' ((Get-Code (Invoke-Api -Method POST -Path '/api/v1/depts' -Session $adminS -Body @{ parentId = $did1; deptName = $childName; orderNum = 92; status = 1 })) -eq 13018) ''
    Check '有子部门的部门不可删（13016）' ((Get-Code (Invoke-Api -Method DELETE -Path ('/api/v1/depts/' + $did1) -Session $adminS)) -eq 13016) ''
    $treeJson = (Get-Data (Invoke-Api -Path '/api/v1/depts/tree' -Session $adminS) | ConvertTo-Json -Depth 8 -Compress)
    Check '部门树包含新建的子部门' ($treeJson -match $childName) '树里能找到'
    if ($did2) { Check '删叶子部门' ((Get-Code (Invoke-Api -Method DELETE -Path ('/api/v1/depts/' + $did2) -Session $adminS)) -eq 200) '' }
    Check '再删父部门' ((Get-Code (Invoke-Api -Method DELETE -Path ('/api/v1/depts/' + $did1) -Session $adminS)) -eq 200) ''
}

# ---------- 五、权限缓存即时生效 ----------
Write-Log ''
Write-Log '【五】授权 / 回收即时生效（权限缓存失效）'
$viewer = Login 'viewer' '123456'
$viewerS = $viewer.Session
Check 'viewer 登录' ((Get-Code $viewer.Result) -eq 200) ''
Check 'viewer 改前无权访问部门树（403）' ((Get-Code (Invoke-Api -Path '/api/v1/depts/tree' -Session $viewerS)) -eq 403) ''
$permId = Find-Id (Get-Rows (Invoke-Api -Path '/api/v1/permissions?page=1&size=500' -Session $adminS)) 'permissionCode' 'system:dept:list'
Check '找到 system:dept:list 权限点' ($null -ne $permId) ("id=" + $permId)
if ($permId) {
    # 这个端点返回的是权限 ID 数组（List<Long>），不是对象数组，直接当数字用
    $cur = @(Get-Rows (Invoke-Api -Path '/api/v1/roles/6/permissions' -Session $adminS))
    Check '给 viewer 的角色加权限' ((Get-Code (Invoke-Api -Method PUT -Path '/api/v1/roles/6/permissions' -Session $adminS -Body @{ permissionIds = (@($cur) + $permId) })) -eq 200) ''
    Check '授权后 viewer 立刻能访问（缓存已失效）' ((Get-Code (Invoke-Api -Path '/api/v1/depts/tree' -Session $viewerS)) -eq 200) ''
    Check '收回 viewer 的该权限' ((Get-Code (Invoke-Api -Method PUT -Path '/api/v1/roles/6/permissions' -Session $adminS -Body @{ permissionIds = @($cur | Where-Object { $_ -ne $permId }) })) -eq 200) ''
    Check '回收后 viewer 立刻被拒（缓存已失效）' ((Get-Code (Invoke-Api -Path '/api/v1/depts/tree' -Session $viewerS)) -eq 403) ''
}

# ---------- 六、申请审批 ----------
Write-Log ''
Write-Log '【六】申请审批（角色申请 / 撤销 / 重复 / 领取 / 驳回 / 留痕 / 临时授权到期 / 权限变更 / 自批）'
$author = Login 'author' '123456'
$authorS = $author.Session
Check 'author 登录' ((Get-Code $author.Result) -eq 200) ''

# 反复跑同一个库时，遗留的"待处理工单"会让 13014 去重把新申请直接拒掉 —— 脚本自己先收尾
Clear-PendingApplies $authorS 'author'
Clear-PendingApplies $adminS 'admin'

# 还要把 author 的角色复位成只有 ROLE_AUTHOR：前几轮审批通过会把 ROLE_VIEWER/ROLE_AUDITOR
# 真的授给他，再申请就会撞"你已经拥有角色 xx，无需重复申请"（400）。
$authorId = @(Get-Rows (Invoke-Api -Path '/api/v1/users?page=1&size=5&username=author' -Session $adminS))[0].id
$allRoles = Get-Rows (Invoke-Api -Path '/api/v1/roles/all' -Session $adminS)
$authorRoleId = (@($allRoles) | Where-Object { $_.roleCode -eq 'ROLE_AUTHOR' } | Select-Object -First 1).id
if ($authorId -and $authorRoleId) {
    Invoke-Api -Method PUT -Path ('/api/v1/users/' + $authorId + '/roles') -Session $adminS -Body @{ roleIds = @($authorRoleId) } | Out-Null
    Write-Log '  （author 的角色已复位为 ROLE_AUTHOR，保证申请用例可反复跑）'
}

$r1 = Invoke-Api -Method POST -Path '/api/v1/applies/role' -Session $authorS -Body @{ applyType = 1; targetRoleId = 6; reason = '巡检：申请只读访客角色' }
Check '提交角色申请' ((Get-Code $r1) -eq 200) ("code=" + (Get-Code $r1) + " msg=" + (Get-Msg $r1))
$aid1 = Apply-Id ([string](Get-Data $r1)) $authorS
Check '按工单号找回 id' ($null -ne $aid1) ("id=" + $aid1)
Check '重复提交被拒（13014）' ((Get-Code (Invoke-Api -Method POST -Path '/api/v1/applies/role' -Session $authorS -Body @{ applyType = 1; targetRoleId = 6; reason = '巡检：重复提交' })) -eq 13014) ''
if ($aid1) {
    Check '申请人撤销工单' ((Get-Code (Invoke-Api -Method PUT -Path ('/api/v1/applies/' + $aid1 + '/cancel') -Session $authorS)) -eq 200) ''
    $st = (Get-Data (Invoke-Api -Path ('/api/v1/applies/' + $aid1) -Session $adminS)).status
    Check '撤销后状态=4' ($st -eq 4) ("status=" + $st)
    Check '已撤销的工单不能再审批（13012）' ((Get-Code (Invoke-Api -Method PUT -Path ('/api/v1/applies/' + $aid1 + '/audit') -Session $adminS -Body @{ pass = $true; opinion = 'x' })) -eq 13012) ''
}

$r3 = Invoke-Api -Method POST -Path '/api/v1/applies/role' -Session $authorS -Body @{ applyType = 1; targetRoleId = 6; reason = '巡检：重新申请' }
Check '撤销后可以重新提交' ((Get-Code $r3) -eq 200) ("code=" + (Get-Code $r3))
$aid2 = Apply-Id ([string](Get-Data $r3)) $authorS
Check '拿到第二张工单 id' ($null -ne $aid2) ("id=" + $aid2)
if ($aid2) {
    Check '管理员领取工单' ((Get-Code (Invoke-Api -Method PUT -Path ('/api/v1/applies/' + $aid2 + '/claim') -Session $adminS)) -eq 200) ''
    Check '驳回不填意见被拒（13013）' ((Get-Code (Invoke-Api -Method PUT -Path ('/api/v1/applies/' + $aid2 + '/audit') -Session $adminS -Body @{ pass = $false })) -eq 13013) ''
    Check '带意见驳回成功' ((Get-Code (Invoke-Api -Method PUT -Path ('/api/v1/applies/' + $aid2 + '/audit') -Session $adminS -Body @{ pass = $false; opinion = '巡检：驳回一次看看' })) -eq 200) ''
    $st2 = (Get-Data (Invoke-Api -Path ('/api/v1/applies/' + $aid2) -Session $adminS)).status
    Check '驳回后状态=3' ($st2 -eq 3) ("status=" + $st2)
    $tl = (Get-Rows (Invoke-Api -Path ('/api/v1/applies/' + $aid2 + '/timeline') -Session $adminS)).Count
    Check '时间线记下提交+领取+驳回' ($tl -ge 3) ("留痕 " + $tl + " 条")
}

if (-not $SkipSlow) {
    $fmt = 'yyyy-MM-dd HH:mm:ss'

    # 第一张：600 秒的临时授权，用来验"临期列表里能看到"
    $st0 = (Get-Date); $en0 = $st0.AddSeconds(600)
    $r4 = Invoke-Api -Method POST -Path '/api/v1/applies/temporary' -Session $authorS -Body @{
        applyType = 4; targetRoleId = 5; startTime = $st0.ToString($fmt); endTime = $en0.ToString($fmt); reason = '巡检：申请 600 秒临时授权'
    }
    Check '提交临时授权申请' ((Get-Code $r4) -eq 200) ("code=" + (Get-Code $r4) + " msg=" + (Get-Msg $r4))
    $aid3 = Apply-Id ([string](Get-Data $r4)) $authorS
    if ($aid3) {
        Check '批准临时授权' ((Get-Code (Invoke-Api -Method PUT -Path ('/api/v1/applies/' + $aid3 + '/audit') -Session $adminS -Body @{ pass = $true; opinion = '巡检：批准' })) -eq 200) ''
        $g1 = @(Get-Rows (Invoke-Api -Path '/api/v1/system/grants/expiring' -Session $adminS)).Count
        Check '临期临时授权列表能看到它' ($g1 -ge 1) ("临期 " + $g1 + " 条")

        # 第二张：15 秒的临时授权，等它过期后手动触发回收，验"真的会被收走"
        $st1 = (Get-Date); $en1 = $st1.AddSeconds(15)
        $r5t = Invoke-Api -Method POST -Path '/api/v1/applies/temporary' -Session $authorS -Body @{
            applyType = 4; targetRoleId = 6; startTime = $st1.ToString($fmt); endTime = $en1.ToString($fmt); reason = '巡检：申请 15 秒临时授权'
        }
        $aid4 = Apply-Id ([string](Get-Data $r5t)) $authorS
        if ($aid4) {
            Check '批准 15 秒临时授权' ((Get-Code (Invoke-Api -Method PUT -Path ('/api/v1/applies/' + $aid4 + '/audit') -Session $adminS -Body @{ pass = $true; opinion = '巡检：批准短时授权' })) -eq 200) ''
            Write-Log '  ...  等 17 秒，让 15 秒的临时授权过期'
            Start-Sleep -Seconds 17
            $exp = Invoke-Api -Method POST -Path '/api/v1/system/grants/expire' -Session $adminS
            $recycled = Get-Data $exp
            Check '手动触发到期回收（至少收 1 条）' ((Get-Code $exp) -eq 200 -and $recycled -ge 1) ("回收=" + $recycled)
            $left = Get-Rows (Invoke-Api -Path '/api/v1/system/grants/expiring' -Session $adminS)
            # 600 秒那条还在，15 秒那条（roleId=6）应该已经被收走
            $still6 = @($left | Where-Object { $_.roleId -eq 6 }).Count
            Check '过期那条被收走（临期列表里不再有它）' ($still6 -eq 0) ("roleId=6 剩余 " + $still6 + " 条，临期共 " + $left.Count + " 条")
        }
    }
}
$self = Invoke-Api -Method POST -Path '/api/v1/applies/role' -Session $adminS -Body @{ applyType = 1; targetRoleId = 5; reason = '巡检：管理员给自己申请' }
$selfCode = Get-Code $self
if ($selfCode -eq 200) {
    $aid6 = Apply-Id ([string](Get-Data $self)) $adminS
    Check '不能审批自己提交的工单（13023）' ((Get-Code (Invoke-Api -Method PUT -Path ('/api/v1/applies/' + $aid6 + '/audit') -Session $adminS -Body @{ pass = $true; opinion = '自批' })) -eq 13023) ''
} else {
    Check '管理员给自己申请被拒（13009/13023/已拥有 400）' (@(13009, 13023, 13014, 400) -contains $selfCode) ("code=" + $selfCode + " msg=" + (Get-Msg $self))
}
$sTotal = (Get-Data (Invoke-Api -Path '/api/v1/applies/stats' -Session $adminS)).total
Check '申请统计有数据' ($sTotal -ge 1) ("total=" + $sTotal)

# ---------- 七、系统运维 ----------
Write-Log ''
Write-Log '【七】系统运维（缓存 / 在线用户 / 登录锁定 / 登录日志 / 操作日志 / 字典）'
Check '读鉴权缓存统计' ((Get-Code (Invoke-Api -Path '/api/v1/system/cache/permissions' -Session $adminS)) -eq 200) ''
Check '清空鉴权缓存' ((Get-Code (Invoke-Api -Method DELETE -Path '/api/v1/system/cache/permissions' -Session $adminS)) -eq 200) ''
$onCount = (Get-Rows (Invoke-Api -Path '/api/v1/system/online-users' -Session $adminS)).Count
Check '在线用户列表非空' ($onCount -ge 1) ("在线 " + $onCount + " 个")

$lockUser = 'lk' + $alpha.ToLower()
Check '建锁定测试账号' ((Get-Code (Invoke-Api -Method POST -Path '/api/v1/users' -Session $adminS -Body @{ username = $lockUser; password = $newPwd; nickname = '锁定测试'; status = 1; deptId = 101 })) -eq 200) ''
$lastCode = $null
for ($i = 1; $i -le 6; $i++) {
    $lastCode = Get-Code (Login $lockUser 'Wrong#pass2026').Result
    if ($lastCode -eq 13025) { break }
}
Check '连续错密码触发账号锁定（13025）' ($lastCode -eq 13025) ("第 " + $i + " 次 code=" + $lastCode)
$locksData = Get-Data (Invoke-Api -Path '/api/v1/system/login-locks' -Session $adminS)
$lockedCount = if ($locksData -and $locksData.lockedAccounts) { @($locksData.lockedAccounts).Count } else { 0 }
Check '登录锁定列表能查到' ($lockedCount -ge 1) ("锁定 " + $lockedCount + " 个（策略上限 " + $locksData.policy.maxFail + " 次）")
Check '手动解锁' ((Get-Code (Invoke-Api -Method DELETE -Path ('/api/v1/system/login-locks/' + $lockUser) -Session $adminS)) -eq 200) ''
Check '解锁后能正常登录' ((Get-Code (Login $lockUser $newPwd).Result) -eq 200) ''

$llData = Get-Data (Invoke-Api -Path '/api/v1/system/login-logs?page=1&size=5' -Session $adminS)
Check '登录日志分页可查' ($llData.total -ge 1) ("total=" + $llData.total)
$llFail = Get-Data (Invoke-Api -Path '/api/v1/system/login-logs?page=1&size=50&loginStatus=2' -Session $adminS)
Check '按"登录失败"过滤能查到（1=成功 2=失败）' (@($llFail.records).Count -ge 1) ("失败记录 " + @($llFail.records).Count + " 条")
$llOk = Get-Data (Invoke-Api -Path '/api/v1/system/login-logs?page=1&size=50&loginStatus=1' -Session $adminS)
Check '按"登录成功"过滤能查到' (@($llOk.records).Count -ge 1) ("成功记录 " + @($llOk.records).Count + " 条")
Check '最近登录记录可查' ((Get-Rows (Invoke-Api -Path '/api/v1/system/login-logs/recent' -Session $adminS)).Count -ge 1) ''
$olData = Get-Data (Invoke-Api -Path '/api/v1/system/oper-logs?page=1&size=5' -Session $adminS)
Check '操作日志分页可查' ($olData.total -ge 1) ("total=" + $olData.total)
$tmpOper = Join-Path $env:TEMP ('qa-oper-' + $alpha + '.csv')
$oe = Invoke-Api -Path '/api/v1/system/oper-logs/export' -Session $adminS -OutFile $tmpOper
Check '操作日志导出 CSV' ($oe.Status -eq 200 -and $oe.Bytes -gt 50) ("http=" + $oe.Status + " 字节=" + $oe.Bytes)
Remove-Item $tmpOper -Force -ErrorAction SilentlyContinue
$dictData = Get-Data (Invoke-Api -Path '/api/v1/system/dicts' -Session $adminS)
$dictKeys = if ($dictData) { $dictData.PSObject.Properties.Name.Count } else { 0 }
Check '字典分组非空' ($dictKeys -ge 3) ("分组 " + $dictKeys + " 个")
if ($dictData -and $dictData.loginStatuses) {
    $ls = ($dictData.loginStatuses | ForEach-Object { [string]$_.code + '=' + $_.label }) -join ','
    Check '字典里登录结果口径 1=成功 2=失败' ($ls -match '1=成功' -and $ls -match '2=失败') ("loginStatuses=" + $ls)
}

# ---------- 八、边界 ----------
Write-Log ''
Write-Log '【八】边界与异常入参'
Check '页码 0 / 每页 0 有明确回应' ((Get-Code (Invoke-Api -Path '/api/v1/users?page=0&size=0' -Session $adminS)) -eq 200) ''
$p2 = Invoke-Api -Path '/api/v1/users?page=1&size=10000' -Session $adminS
Check '每页 10000 被夹到上限' ((Get-Code $p2) -eq 200 -and (Get-Data $p2).size -le 500) ("size=" + (Get-Data $p2).size)
Check '查询不存在的用户返回业务码' (@(13001, 10003, 400) -contains (Get-Code (Invoke-Api -Path '/api/v1/users/99999999' -Session $adminS))) ''
$bad = Invoke-Api -Method POST -Path '/api/v1/users' -Session $adminS -RawBody '{"username":'
Check '坏 JSON 返回 400' ($bad.Status -eq 400 -or (Get-Code $bad) -eq 400) ("http=" + $bad.Status)
Check '缺必填字段返回 400' ((Get-Code (Invoke-Api -Method POST -Path '/api/v1/users' -Session $adminS -Body @{ nickname = '只有昵称' })) -eq 400) ''
$inj = Invoke-Api -Path ('/api/v1/users?page=1&size=5&username=' + [uri]::EscapeDataString("' OR 1=1 --")) -Session $adminS
Check '搜索框 SQL 注入串被安全处理' ((Get-Code $inj) -eq 200) ("total=" + (Get-Data $inj).total)
Check '超长昵称被长度校验拦住（400）' ((Get-Code (Invoke-Api -Method PUT -Path '/api/v1/users/1' -Session $adminS -Body @{ nickname = ('长' * 200); status = 1 })) -eq 400) ''
Check '翻到很后面的页不报错' ((Get-Code (Invoke-Api -Path '/api/v1/users?page=999&size=10' -Session $adminS)) -eq 200) ''

$chief = Login 'chief' '123456'
$chiefS = $chief.Session
$ra = Invoke-Api -Method POST -Path '/api/v1/applies/role' -Session $authorS -Body @{ applyType = 1; targetRoleId = 6; reason = '巡检：并发审批用例' }
if ((Get-Code $ra) -eq 200) {
    $aidc = Apply-Id ([string](Get-Data $ra)) $authorS
    if ($aidc) {
        $j1 = Invoke-Api -Method PUT -Path ('/api/v1/applies/' + $aidc + '/audit') -Session $adminS -Body @{ pass = $true; opinion = '并发A' }
        $j2 = Invoke-Api -Method PUT -Path ('/api/v1/applies/' + $aidc + '/audit') -Session $chiefS -Body @{ pass = $true; opinion = '并发B' }
        $codes = @((Get-Code $j1), (Get-Code $j2))
        Check '两个人批同一张工单最多只有一个成功' (@($codes | Where-Object { $_ -eq 200 }).Count -le 1) ("codes=" + ($codes -join ','))
        Check '另一个被拦下（13012/403）' (@($codes | Where-Object { $_ -eq 13012 -or $_ -eq 403 }).Count -ge 1) ("codes=" + ($codes -join ',') + " msg2=" + (Get-Msg $j2))
    }
} else {
    Write-Log ('  （跳过并发审批：' + (Get-Msg $ra) + '）')
}

Write-Log ''
Write-Log '=========================================================='
Write-Log (' 结果：PASS ' + $script:pass + ' / FAIL ' + $script:fail + ' / 共 ' + ($script:pass + $script:fail) + ' 项')
Write-Log '=========================================================='
Write-Log ''
Write-Log '⚠️ 本脚本大量改数据。跑单元测试前请重建库：init.sql → init-memberC-addon.sql → init-memberC-seed.sql'

$outPath = if ([System.IO.Path]::IsPathRooted($OutputFile)) { $OutputFile } else { Join-Path (Get-Location) $OutputFile }
[System.IO.File]::WriteAllText($outPath, ($script:lines -join "`r`n"), (New-Object System.Text.UTF8Encoding $false))
Write-Log (' 明细写入 ' + $outPath)
if ($script:fail -gt 0) { exit 1 } else { exit 0 }
