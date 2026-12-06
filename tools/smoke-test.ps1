<#
=============================================================================
 业务域三（成员C）接口冒烟测试
 覆盖：认证 / 用户 / 角色 / 权限 / 部门 / 审批主链路 / 数据权限 / 越权拦截 / 缓存刷新

 用法：
   powershell -ExecutionPolicy Bypass -File .\tools\smoke-test.ps1
   powershell -ExecutionPolicy Bypass -File .\tools\smoke-test.ps1 -Base "http://localhost:8080/cms-memberC"

 前提：
   1. 已执行 sql/init.sql（库 ssm_cms_c 存在且是初始数据）
   2. Tomcat 9 已启动，war 部署在 /cms-memberC
 说明：
   脚本会真实改动数据库（提交/审批/授权/回收），重复运行前请重建库。
=============================================================================
#>
param(
    [string]$Base = "http://localhost:8080/cms-memberC"
)

$ErrorActionPreference = 'Stop'
$script:pass = 0
$script:fail = 0
$script:results = @()

function Assert-That {
    param([bool]$Condition, [string]$Name, [string]$Detail = "")
    if ($Condition) {
        $script:pass++
        Write-Host ("  [PASS] " + $Name) -ForegroundColor Green
    } else {
        $script:fail++
        Write-Host ("  [FAIL] " + $Name + "  " + $Detail) -ForegroundColor Red
    }
    $script:results += [pscustomobject]@{ Name = $Name; Pass = $Condition; Detail = $Detail }
}

function New-Session {
    return New-Object Microsoft.PowerShell.Commands.WebRequestSession
}

# 统一调用：返回 @{ status = HTTP状态码; body = 解析后的 JSON }
function Call-Api {
    param(
        [object]$Session,
        [string]$Method,
        [string]$Path,
        $Body = $null
    )
    $uri = $Base + $Path
    $params = @{
        Method      = $Method
        Uri         = $uri
        ContentType = 'application/json; charset=utf-8'
        UseBasicParsing = $true
    }
    if ($Session -ne $null) { $params.WebSession = $Session }
    if ($Body -ne $null) {
        $params.Body = ($Body | ConvertTo-Json -Depth 6 -Compress)
    }
    try {
        $resp = Invoke-WebRequest @params
        $json = $null
        if ($resp.Content) { try { $json = $resp.Content | ConvertFrom-Json } catch { } }
        return @{ status = [int]$resp.StatusCode; body = $json; raw = $resp.Content }
    } catch {
        $r = $_.Exception.Response
        if ($r -ne $null) {
            $stream = $r.GetResponseStream()
            $reader = New-Object System.IO.StreamReader($stream, [System.Text.Encoding]::UTF8)
            $text = $reader.ReadToEnd()
            $json = $null
            if ($text) { try { $json = $text | ConvertFrom-Json } catch { } }
            return @{ status = [int]$r.StatusCode; body = $json; raw = $text }
        }
        throw
    }
}

function Login {
    param([string]$Username, [string]$Password = "123456")
    $s = New-Session
    $r = Call-Api -Session $s -Method POST -Path "/api/v1/auth/login" -Body @{ username = $Username; password = $Password }
    return @{ session = $s; response = $r }
}

Write-Host ""
Write-Host "=============================================================" -ForegroundColor Cyan
Write-Host " 业务域三 冒烟测试   Base = $Base" -ForegroundColor Cyan
Write-Host "=============================================================" -ForegroundColor Cyan

# ---------------------------------------------------------------- 1. 健康检查
Write-Host "`n[1] 健康检查（免登录）"
$anon = New-Session
$health = Call-Api -Session $anon -Method GET -Path "/api/v1/system/health"
Assert-That ($health.status -eq 200 -and $health.body.data.status -eq "UP") "健康检查返回 UP" ("实际 HTTP=" + $health.status)

# ---------------------------------------------------------------- 2. 未登录拦截
Write-Host "`n[2] 未登录拦截（认证）"
$noAuth = Call-Api -Session $anon -Method GET -Path "/api/v1/users"
Assert-That ($noAuth.status -eq 401) "未登录访问用户列表 → 401" ("实际 HTTP=" + $noAuth.status)
Assert-That ($noAuth.body.code -eq 401) "响应体 code=401" ("实际 code=" + $noAuth.body.code)

# ---------------------------------------------------------------- 3. 错误口令
Write-Host "`n[3] 登录失败路径"
$bad = Login -Username "admin" -Password "wrong-password"
Assert-That ($bad.response.body.code -eq 13003) "错误口令 → code 13003（用户名或密码错误）" ("实际 code=" + $bad.response.body.code)

$disabled = Login -Username "not-exist-user"
Assert-That ($disabled.response.body.code -eq 13003) "用户不存在与密码错误返回同一错误码（防用户名枚举）" ("实际 code=" + $disabled.response.body.code)

# ---------------------------------------------------------------- 4. 管理员登录
Write-Host "`n[4] 管理员登录与当前用户"
$admin = Login -Username "admin"
Assert-That ($admin.response.status -eq 200 -and $admin.response.body.code -eq 200) "admin 登录成功" ("HTTP=" + $admin.response.status)
$adminS = $admin.session
Assert-That ($admin.response.body.data.superAdmin -eq $true) "admin 是超级管理员" ""

$current = Call-Api -Session $adminS -Method GET -Path "/api/v1/auth/current"
Assert-That ($current.body.data.permissions.Count -eq 71) "当前用户权限集完整（71 个，未触发 GROUP_CONCAT 截断）" ("权限数=" + $current.body.data.permissions.Count)
Assert-That ($current.body.data.permissions -contains "report:export") "权限集含末尾的 report:export（截断回归点）" ""
Assert-That ($current.body.data.menus.Count -ge 2) "菜单树按权限返回" ("一级菜单数=" + $current.body.data.menus.Count)
Assert-That ($current.body.data.dataScope -eq 1) "admin 数据范围=全部（1）" ("实际=" + $current.body.data.dataScope)
# 冒烟前置：清空鉴权缓存。
# 原因：脚本会改数据（授权/回收），重复执行时若库里重建过、内存缓存还是旧的，
# 后续角色会拿到上一轮的权限集。真实运维同理：直接改库后必须清缓存或重启。
$preClear = Call-Api -Session $adminS -Method DELETE -Path "/api/v1/system/cache/permissions"
Assert-That ($preClear.body.code -eq 200) "冒烟前置：清空鉴权缓存" ("清理条数=" + $preClear.body.data)

# ---------------------------------------------------------------- 5. 数据权限三档
Write-Host "`n[5] 数据权限三档（同一接口不同角色看到不同行数）"
$adminUsers = Call-Api -Session $adminS -Method GET -Path "/api/v1/users?page=1&size=20"
Assert-That ($adminUsers.body.data.total -eq 6) "admin（全部数据）看到 6 个用户" ("实际=" + $adminUsers.body.data.total)

$chief = Login -Username "chief"
$chiefUsers = Call-Api -Session $chief.session -Method GET -Path "/api/v1/users?page=1&size=20"
Assert-That ($chiefUsers.body.data.total -eq 4) "chief（本部门及以下）看到 4 个用户" ("实际=" + $chiefUsers.body.data.total)

$editor = Login -Username "editor"
$editorUsers = Call-Api -Session $editor.session -Method GET -Path "/api/v1/users?page=1&size=20"
Assert-That ($editorUsers.body.data.total -eq 2) "editor（本部门）看到 2 个用户" ("实际=" + $editorUsers.body.data.total)

$author = Login -Username "author"
$authorUsers = Call-Api -Session $author.session -Method GET -Path "/api/v1/users?page=1&size=20"
Assert-That ($authorUsers.status -eq 403) "author 无用户查询权限 → 403" ("实际 HTTP=" + $authorUsers.status)

# ---------------------------------------------------------------- 6. 垂直越权
Write-Host "`n[6] 垂直越权拦截"
$viewer = Login -Username "viewer"
$viewerUsers = Call-Api -Session $viewer.session -Method GET -Path "/api/v1/users"
Assert-That ($viewerUsers.status -eq 403 -and $viewerUsers.body.code -eq 403) "viewer 调用户列表 → 403" ("HTTP=" + $viewerUsers.status)
$viewerCreateRole = Call-Api -Session $viewer.session -Method POST -Path "/api/v1/roles" -Body @{ roleCode = "ROLE_HACK"; roleName = "越权角色" }
Assert-That ($viewerCreateRole.status -eq 403) "viewer 新增角色 → 403" ("HTTP=" + $viewerCreateRole.status)
$viewerPerms = Call-Api -Session $viewer.session -Method GET -Path "/api/v1/permissions"
Assert-That ($viewerPerms.status -eq 403) "viewer 查权限列表 → 403" ("HTTP=" + $viewerPerms.status)

# ---------------------------------------------------------------- 7. 参数校验
Write-Host "`n[7] 参数校验与业务校验"
$badUser = Call-Api -Session $adminS -Method POST -Path "/api/v1/users" -Body @{ username = "x"; password = "1"; nickname = "" }
Assert-That ($badUser.status -eq 400) "用户名/密码/昵称不合法 → 400" ("HTTP=" + $badUser.status)

$dupCode = Call-Api -Session $adminS -Method POST -Path "/api/v1/roles" -Body @{ roleCode = "ROLE_ADMIN"; roleName = "重复编码" }
Assert-That ($dupCode.body.code -eq 10004) "角色编码重复 → 10004" ("code=" + $dupCode.body.code)

$delAdminRole = Call-Api -Session $adminS -Method DELETE -Path "/api/v1/roles/1"
Assert-That ($delAdminRole.body.code -eq 13021) "删除内置超管角色 → 13021" ("code=" + $delAdminRole.body.code)

$delSelf = Call-Api -Session $adminS -Method DELETE -Path "/api/v1/users/1"
Assert-That ($delSelf.body.code -eq 13022) "删除自己 → 13022" ("code=" + $delSelf.body.code)

# ---------------------------------------------------------------- 8. 审批主链路：角色申请
Write-Host "`n[8] 审批主链路 · 角色申请 → 领取 → 通过 → 授权落库 → 即时生效"
$viewerBefore = Call-Api -Session $viewer.session -Method GET -Path "/api/v1/auth/current"
$viewerPermBefore = $viewerBefore.body.data.permissions.Count

# 8.1 重复申请拦截（库里已有一条 viewer 申请 ROLE_AUTHOR 的待审工单）
$dupApply = Call-Api -Session $viewer.session -Method POST -Path "/api/v1/applies/role" -Body @{ applyType = 1; roleIds = @(5); reason = "再申请一次看看" }
Assert-That ($dupApply.body.code -eq 13014) "重复提交同类申请 → 13014" ("code=" + $dupApply.body.code)

# 8.2 我的申请
$myApplies = Call-Api -Session $viewer.session -Method GET -Path "/api/v1/applies/my?page=1&size=10"
Assert-That ($myApplies.body.data.total -ge 1) "viewer 能查到自己提交的工单" ("条数=" + $myApplies.body.data.total)
$applyId = $myApplies.body.data.records[0].id

# 8.3 管理人不能审批自己提交的工单
$auditSelf = Call-Api -Session $viewer.session -Method PUT -Path ("/api/v1/applies/" + $applyId + "/audit") -Body @{ pass = $true; opinion = "自己批自己" }
Assert-That (($auditSelf.status -eq 403) -or ($auditSelf.body.code -eq 13023)) "审批自己提交的工单被拒" ("HTTP=" + $auditSelf.status + " code=" + $auditSelf.body.code)

# 8.4 详情带时间线
$detail = Call-Api -Session $adminS -Method GET -Path ("/api/v1/applies/" + $applyId)
Assert-That ($detail.body.data.canAudit -eq $true) "管理员可审批该工单（canAudit=true）" ("reason=" + $detail.body.data.cannotAuditReason)
Assert-That ($detail.body.data.timeline.Count -ge 1) "工单已有审批时间线" ("节点数=" + $detail.body.data.timeline.Count)

# 8.5 领取 → 审批通过
$claim = Call-Api -Session $adminS -Method PUT -Path ("/api/v1/applies/" + $applyId + "/claim")
Assert-That ($claim.status -eq 200 -and $claim.body.code -eq 200) "管理员领取工单成功" ("HTTP=" + $claim.status)

$approve = Call-Api -Session $adminS -Method PUT -Path ("/api/v1/applies/" + $applyId + "/audit") -Body @{ pass = $true; opinion = "同意，赋予投稿人角色" }
Assert-That ($approve.status -eq 200 -and $approve.body.code -eq 200) "审批通过" ("HTTP=" + $approve.status + " code=" + $approve.body.code)

# 8.6 权限即时生效（viewer 未重新登录，权限集立刻变化）
$viewerAfter = Call-Api -Session $viewer.session -Method GET -Path "/api/v1/auth/current"
$viewerPermAfter = $viewerAfter.body.data.permissions.Count
Assert-That ($viewerPermAfter -gt $viewerPermBefore) "授权后 viewer 权限集即时扩大（无需重新登录）" ("前=" + $viewerPermBefore + " 后=" + $viewerPermAfter)
Assert-That ($viewerAfter.body.data.roles -contains "ROLE_AUTHOR") "viewer 已获得 ROLE_AUTHOR" ""

# 8.7 重复审批被状态机拦掉
$reAudit = Call-Api -Session $adminS -Method PUT -Path ("/api/v1/applies/" + $applyId + "/audit") -Body @{ pass = $true; opinion = "再批一次" }
Assert-That ($reAudit.body.code -eq 13012) "重复审批同一工单 → 13012（状态机）" ("code=" + $reAudit.body.code)

# 8.8 驳回必须填意见
$newApply = Call-Api -Session $viewer.session -Method POST -Path "/api/v1/applies/role" -Body @{ applyType = 1; roleIds = @(3); reason = "想试试编辑角色" }
Assert-That ($newApply.body.code -eq 200) "提交新的角色申请（编辑）成功" ("code=" + $newApply.body.code)
$newApplyNo = $newApply.body.data
$newApplyList = Call-Api -Session $adminS -Method GET -Path "/api/v1/applies?page=1&size=5&status=0"
$newApplyId = $newApplyList.body.data.records[0].id
$rejectNoReason = Call-Api -Session $adminS -Method PUT -Path ("/api/v1/applies/" + $newApplyId + "/audit") -Body @{ pass = $false }
Assert-That ($rejectNoReason.body.code -eq 13013) "驳回不填意见 → 13013" ("code=" + $rejectNoReason.body.code)
$reject = Call-Api -Session $adminS -Method PUT -Path ("/api/v1/applies/" + $newApplyId + "/audit") -Body @{ pass = $false; opinion = "编辑角色涉及内容审核，暂不授予" }
Assert-That ($reject.body.code -eq 200) "驳回成功（带意见）" ("code=" + $reject.body.code)

# ---------------------------------------------------------------- 9. 权限变更 → 审批 → 落库
Write-Host "`n[9] 权限变更申请 → 审批 → 角色权限覆盖 + 缓存刷新"
$permChange = Call-Api -Session $editor.session -Method POST -Path "/api/v1/applies/permission" -Body @{ applyType = 2; targetRoleId = 6; permissionIds = @(8, 80, 95, 10); reason = "只读访客需要看分类菜单" }
Assert-That ($permChange.body.code -eq 200) "editor 提交权限变更申请" ("code=" + $permChange.body.code)
$changeList = Call-Api -Session $adminS -Method GET -Path "/api/v1/applies?page=1&size=5&applyType=2&status=0"
$changeId = $changeList.body.data.records[0].id
$changeAudit = Call-Api -Session $adminS -Method PUT -Path ("/api/v1/applies/" + $changeId + "/audit") -Body @{ pass = $true; opinion = "同意，补充分类菜单权限" }
Assert-That ($changeAudit.body.code -eq 200) "权限变更审批通过" ("code=" + $changeAudit.body.code)
$viewerAfterChange = Call-Api -Session $viewer.session -Method GET -Path "/api/v1/auth/current"
Assert-That ($viewerAfterChange.body.data.permissions -contains "category:menu") "变更落库后 viewer 立刻拿到 category:menu" ""

# ---------------------------------------------------------------- 10. 角色授权即时生效 + 回收即时失效
Write-Host "`n[10] 角色授权 / 回收的即时生效（鉴权缓存刷新）"
$beforeGrant = Call-Api -Session $viewer.session -Method GET -Path "/api/v1/permissions"
Assert-That ($beforeGrant.status -eq 403) "授权前 viewer 调权限列表 → 403" ("HTTP=" + $beforeGrant.status)

$grant = Call-Api -Session $adminS -Method PUT -Path "/api/v1/roles/6/permissions" -Body @{ permissionIds = @(8, 80, 95, 10, 40) }
Assert-That ($grant.body.code -eq 200) "给 ROLE_VIEWER 授予 system:perm:list" ("code=" + $grant.body.code)

$afterGrant = Call-Api -Session $viewer.session -Method GET -Path "/api/v1/permissions"
Assert-That ($afterGrant.status -eq 200) "授权后同一次会话立刻可访问（无需重登）" ("HTTP=" + $afterGrant.status)

$revoke = Call-Api -Session $adminS -Method PUT -Path "/api/v1/roles/6/permissions" -Body @{ permissionIds = @(8, 80, 95, 10) }
Assert-That ($revoke.body.code -eq 200) "回收 system:perm:list" ("code=" + $revoke.body.code)
$afterRevoke = Call-Api -Session $viewer.session -Method GET -Path "/api/v1/permissions"
Assert-That ($afterRevoke.status -eq 403) "回收后同一次会话立刻被拦（403）" ("HTTP=" + $afterRevoke.status)

# ---------------------------------------------------------------- 11. 权限回收工单
Write-Host "`n[11] 权限回收工单 → 审批 → 收回角色"
$recover = Call-Api -Session $chief.session -Method POST -Path "/api/v1/applies/recover" -Body @{ applyType = 3; targetUserId = 6; roleIds = @(5); reason = "试用期结束，收回投稿人角色" }
Assert-That ($recover.body.code -eq 200) "chief 提交权限回收申请（发起人不能是审批人）" ("code=" + $recover.body.code)
$recoverList = Call-Api -Session $adminS -Method GET -Path "/api/v1/applies?page=1&size=5&applyType=3&status=0"
$recoverId = $recoverList.body.data.records[0].id
$recoverAudit = Call-Api -Session $adminS -Method PUT -Path ("/api/v1/applies/" + $recoverId + "/audit") -Body @{ pass = $true; opinion = "同意回收" }
Assert-That ($recoverAudit.body.code -eq 200) "回收审批通过" ("code=" + $recoverAudit.body.code)
$viewerAfterRecover = Call-Api -Session $viewer.session -Method GET -Path "/api/v1/auth/current"
Assert-That (-not ($viewerAfterRecover.body.data.roles -contains "ROLE_AUTHOR")) "回收落库后 viewer 不再拥有 ROLE_AUTHOR" ""
$recoverDetail = Call-Api -Session $adminS -Method GET -Path ("/api/v1/applies/" + $recoverId)
Assert-That ($recoverDetail.body.data.timeline.Count -ge 3) "回收工单留痕完整（提交/审批/生效）" ("节点数=" + $recoverDetail.body.data.timeline.Count)

# ---------------------------------------------------------------- 12. 看板 / 矩阵 / 缓存 / 日志
Write-Host "`n[12] 看板、权限矩阵、缓存与操作日志"
$stats = Call-Api -Session $adminS -Method GET -Path "/api/v1/applies/stats"
Assert-That ($stats.body.data.total -ge 3) "审批看板有统计" ("total=" + $stats.body.data.total)

$matrix = Call-Api -Session $adminS -Method GET -Path "/api/v1/permissions/matrix"
Assert-That ($matrix.body.data.roles.Count -ge 6) "权限矩阵含全部角色" ("角色数=" + $matrix.body.data.roles.Count)

$deptTree = Call-Api -Session $adminS -Method GET -Path "/api/v1/depts/tree"
Assert-That ($deptTree.body.data.Count -eq 2) "部门树两个根节点（内容中心/技术中心）" ("根数=" + $deptTree.body.data.Count)

$cache = Call-Api -Session $adminS -Method GET -Path "/api/v1/system/cache/permissions"
Assert-That ($cache.body.code -eq 200) "可查询鉴权缓存状态" ("size=" + $cache.body.data.size)

$clearCache = Call-Api -Session $adminS -Method DELETE -Path "/api/v1/system/cache/permissions"
Assert-That ($clearCache.body.code -eq 200) "可清空鉴权缓存" ("清理条数=" + $clearCache.body.data)

$operLogs = Call-Api -Session $adminS -Method GET -Path "/api/v1/system/oper-logs?page=1&size=10"
Assert-That ($operLogs.body.data.total -gt 0) "操作日志已留痕（@OperLog 生效）" ("日志条数=" + $operLogs.body.data.total)

# ---------------------------------------------------------------- 13. 退出登录
Write-Host "`n[13] 退出登录后旧会话失效"
$logout = Call-Api -Session $author.session -Method POST -Path "/api/v1/auth/logout"
Assert-That ($logout.body.code -eq 200) "author 退出成功" ("code=" + $logout.body.code)
$afterLogout = Call-Api -Session $author.session -Method GET -Path "/api/v1/auth/current"
Assert-That ($afterLogout.status -eq 401) "退出后旧会话访问 → 401" ("HTTP=" + $afterLogout.status)

# ---------------------------------------------------------------- 14. 登录失败锁定
Write-Host "`n[14] 登录失败锁定 → 锁定期间拒绝 → 管理员解锁"
# 用 auditor 做爆破测试（脚本其他位置不依赖它的登录态稳定性）
$lastFail = $null
for ($i = 1; $i -le 5; $i++) {
    $lastFail = Login -Username "auditor" -Password ("wrong-pass-" + $i)
}
Assert-That ($lastFail.response.body.code -eq 13003) "连续 5 次错误口令，第 5 次仍返回 13003" ("code=" + $lastFail.response.body.code)

# 第 6 次：即使用正确口令，也应被锁定拦下（关键：锁定判断在密码校验之前）
$lockedTry = Login -Username "auditor" -Password "123456"
Assert-That ($lockedTry.response.body.code -eq 13025) "锁定后用正确口令也返回 13025" ("code=" + $lockedTry.response.body.code)

$locks = Call-Api -Session $adminS -Method GET -Path "/api/v1/system/login-locks"
$lockedNames = @()
foreach ($item in $locks.body.data.lockedAccounts) { $lockedNames += $item.username }
Assert-That ($lockedNames -contains "auditor") "锁定清单里能看到 auditor" ("清单=" + ($lockedNames -join ","))
Assert-That ($locks.body.data.policy.maxFail -eq 5) "锁定阈值来自配置（5 次）" ("实际=" + $locks.body.data.policy.maxFail)

$unlock = Call-Api -Session $adminS -Method DELETE -Path "/api/v1/system/login-locks/auditor"
Assert-That ($unlock.body.data -eq $true) "管理员解锁 auditor" ("data=" + $unlock.body.data)

$auditorRetry = Login -Username "auditor"
Assert-That ($auditorRetry.response.body.code -eq 200) "解锁后可正常登录" ("code=" + $auditorRetry.response.body.code)
$auditor = $auditorRetry

# ---------------------------------------------------------------- 15. 弱口令校验
Write-Host "`n[15] 弱口令校验（注册 / 重置密码都拦截）"
$weak1 = Call-Api -Session $anon -Method POST -Path "/api/v1/auth/register" -Body @{ username = "weakuser1"; password = "12345678"; nickname = "弱口令1" }
Assert-That ($weak1.body.code -eq 13026) "注册口令 12345678 → 13026" ("code=" + $weak1.body.code)

$weak2 = Call-Api -Session $anon -Method POST -Path "/api/v1/auth/register" -Body @{ username = "weakuser2"; password = "abcdefghij"; nickname = "弱口令2" }
Assert-That ($weak2.body.code -eq 13026) "注册纯字母口令 → 13026" ("code=" + $weak2.body.code)

$weak3 = Call-Api -Session $anon -Method POST -Path "/api/v1/auth/register" -Body @{ username = "weakuser3"; password = "weakuser3a1"; nickname = "弱口令3" }
Assert-That ($weak3.body.code -eq 13026) "口令包含用户名 → 13026" ("code=" + $weak3.body.code)

$weak4 = Call-Api -Session $adminS -Method PUT -Path "/api/v1/users/3/password" -Body @{ newPassword = "12345678" }
Assert-That ($weak4.body.code -eq 13026) "管理员重置为弱口令 → 13026" ("code=" + $weak4.body.code)

$strongRegister = Call-Api -Session $anon -Method POST -Path "/api/v1/auth/register" -Body @{ username = "labuser01"; password = "Lab@2026xy"; nickname = "合规用户" }
Assert-That ($strongRegister.body.code -eq 200) "合规口令注册成功" ("code=" + $strongRegister.body.code)
$labUserId = $strongRegister.body.data.userId
$cleanupUser = Call-Api -Session $adminS -Method DELETE -Path ("/api/v1/users/" + $labUserId)
Assert-That ($cleanupUser.body.code -eq 200) "清理注册出来的测试账号" ("code=" + $cleanupUser.body.code)

# ---------------------------------------------------------------- 16. 用户导出
Write-Host "`n[16] 用户导出（CSV，数据权限与列表一致）"
function Call-Raw {
    param([object]$Session, [string]$Path)
    $params = @{ Method = 'GET'; Uri = ($Base + $Path); UseBasicParsing = $true; Headers = @{} }
    if ($Session -ne $null) { $params.WebSession = $Session }
    try {
        $resp = Invoke-WebRequest @params
        return @{ status = [int]$resp.StatusCode; text = [string]$resp.Content; headers = $resp.Headers }
    } catch {
        $r = $_.Exception.Response
        if ($r -ne $null) {
            $reader = New-Object System.IO.StreamReader($r.GetResponseStream(), [System.Text.Encoding]::UTF8)
            return @{ status = [int]$r.StatusCode; text = $reader.ReadToEnd(); headers = $null }
        }
        throw
    }
}
$adminCsv = Call-Raw -Session $adminS -Path "/api/v1/users/export"
$adminLines = @($adminCsv.text -split "`r`n" | Where-Object { $_ -ne "" })
Assert-That ($adminCsv.status -eq 200) "admin 导出成功" ("HTTP=" + $adminCsv.status)
Assert-That ($adminLines.Count -eq 7) "admin 导出 1 行表头 + 6 行数据" ("行数=" + $adminLines.Count)
Assert-That ($adminCsv.text.Contains("系统管理员")) "导出内容含中文且未乱码" ""
Assert-That ($adminCsv.text.Contains('"用户ID"')) "表头存在" ""

$chiefCsv = Call-Raw -Session $chief.session -Path "/api/v1/users/export"
$chiefLines = @($chiefCsv.text -split "`r`n" | Where-Object { $_ -ne "" })
Assert-That ($chiefLines.Count -eq 5) "chief（本部门及以下）只导出 1 行表头 + 4 行数据" ("行数=" + $chiefLines.Count)

$editorCsv = Call-Raw -Session $editor.session -Path "/api/v1/users/export"
Assert-That ($editorCsv.status -eq 403) "editor 有数据范围但无导出权限 → 403（两层权限分开）" ("HTTP=" + $editorCsv.status)

$viewerCsv = Call-Raw -Session $viewer.session -Path "/api/v1/users/export"
Assert-That ($viewerCsv.status -eq 403) "viewer 无导出权限 → 403" ("HTTP=" + $viewerCsv.status)

# ---------------------------------------------------------------- 17. 在线用户与强制下线
Write-Host "`n[17] 在线用户列表 → 强制下线 → 禁用账号即踢人"
$online = Call-Api -Session $adminS -Method GET -Path "/api/v1/system/online-users"
Assert-That ($online.body.code -eq 200) "可查询在线用户" ("code=" + $online.body.code)
Assert-That ($online.body.data.Count -ge 3) "在线列表至少 3 个会话" ("数量=" + $online.body.data.Count)

$selfRow = $online.body.data | Where-Object { $_.current -eq $true } | Select-Object -First 1
Assert-That ($selfRow -ne $null -and $selfRow.username -eq "admin") "当前请求者被标记为 current" ("username=" + $(if ($selfRow) { $selfRow.username } else { "无" }))

$viewerRow = $online.body.data | Where-Object { $_.username -eq "viewer" } | Select-Object -First 1
Assert-That ($viewerRow -ne $null) "在线列表里能看到 viewer" ""

if ($viewerRow -ne $null) {
    $kick = Call-Api -Session $adminS -Method DELETE -Path ("/api/v1/system/online-users/" + $viewerRow.sessionId)
    Assert-That ($kick.body.data -eq $true) "踢掉 viewer 的会话" ("data=" + $kick.body.data)
    $viewerAfterKick = Call-Api -Session $viewer.session -Method GET -Path "/api/v1/auth/current"
    Assert-That ($viewerAfterKick.status -eq 401) "被踢后 viewer 请求 → 401" ("HTTP=" + $viewerAfterKick.status)
}

# 禁用即踢人：auditor 在线时被禁用，其会话应立刻失效
$disable = Call-Api -Session $adminS -Method PUT -Path "/api/v1/users/4/status" -Body @{ status = 0 }
Assert-That ($disable.body.code -eq 200) "禁用 auditor" ("code=" + $disable.body.code)
$auditorAfterDisable = Call-Api -Session $auditor.session -Method GET -Path "/api/v1/auth/current"
Assert-That ($auditorAfterDisable.status -eq 401) "禁用后 auditor 会话立即失效 → 401" ("HTTP=" + $auditorAfterDisable.status)
$enable = Call-Api -Session $adminS -Method PUT -Path "/api/v1/users/4/status" -Body @{ status = 1 }
Assert-That ($enable.body.code -eq 200) "恢复 auditor 启用状态" ("code=" + $enable.body.code)

# ---------------------------------------------------------------- 18. 防重复提交
Write-Host "`n[18] 防重复提交（同一请求体 3 秒内只放行一次）"
$dupBody = @{ username = "dupuser01"; password = "Lab@2026zz"; nickname = "重复提交测试"; roleIds = @() }
$dupFirst = Call-Api -Session $adminS -Method POST -Path "/api/v1/users" -Body $dupBody
Assert-That ($dupFirst.body.code -eq 200) "第一次提交成功" ("code=" + $dupFirst.body.code)
$dupId = $dupFirst.body.data

$dupSecond = Call-Api -Session $adminS -Method POST -Path "/api/v1/users" -Body $dupBody
Assert-That ($dupSecond.body.code -eq 10002) "3 秒内相同请求体 → 10002 防重复提交" ("code=" + $dupSecond.body.code)

Start-Sleep -Milliseconds 3200
$dupThird = Call-Api -Session $adminS -Method POST -Path "/api/v1/users" -Body $dupBody
Assert-That ($dupThird.body.code -eq 13002) "过了时间窗后允许再次提交（此时命中用户名唯一校验 13002）" ("code=" + $dupThird.body.code)

$dupOther = Call-Api -Session $adminS -Method POST -Path "/api/v1/users" -Body @{ username = "dupuser02"; password = "Lab@2026zz"; nickname = "不同参数测试"; roleIds = @() }
Assert-That ($dupOther.body.code -eq 200) "不同请求体不会被误拦" ("code=" + $dupOther.body.code)
$dupOtherId = $dupOther.body.data

$del1 = Call-Api -Session $adminS -Method DELETE -Path ("/api/v1/users/" + $dupId)
$del2 = Call-Api -Session $adminS -Method DELETE -Path ("/api/v1/users/" + $dupOtherId)
Assert-That ($del1.body.code -eq 200 -and $del2.body.code -eq 200) "清理两个测试账号" ("code=" + $del1.body.code + "/" + $del2.body.code)

# ---------------------------------------------------------------- 19. 临时授权
Write-Host "`n[19] 临时授权：提交 → 审批 → 生效 → 到期自动回收"
# 用 author 做本轮（viewer 的 apply:submit 在第 10 组演示授权/回收时被临时摘掉过）
$grantUser = Login -Username "author"
Assert-That ($grantUser.response.body.code -eq 200) "author 登录（提交临时授权用）" ("code=" + $grantUser.response.body.code)

$tempEnd = (Get-Date).AddSeconds(25).ToString("yyyy-MM-dd HH:mm:ss")
$tempSubmit = Call-Api -Session $grantUser.session -Method POST -Path "/api/v1/applies/temporary" -Body @{
    applyType = 4; roleIds = @(3); reason = "临时顶岗，需要编辑权限"; endTime = $tempEnd
}
Assert-That ($tempSubmit.body.code -eq 200) "提交临时授权申请（ROLE_EDITOR，25 秒后到期）" ("code=" + $tempSubmit.body.code)

$tempQueue = Call-Api -Session $adminS -Method GET -Path "/api/v1/applies?page=1&size=5&applyType=4&status=0"
Assert-That ($tempQueue.body.data.total -ge 1) "工单进入待审批队列（类型=临时授权）" ("total=" + $tempQueue.body.data.total)
$tempId = $tempQueue.body.data.records[0].id

$tempAudit = Call-Api -Session $adminS -Method PUT -Path ("/api/v1/applies/" + $tempId + "/audit") -Body @{ pass = $true; opinion = "同意临时授权" }
Assert-That ($tempAudit.body.code -eq 200) "审批通过（临时授权落库）" ("code=" + $tempAudit.body.code + " " + $tempAudit.body.message)

$v2 = Call-Api -Session $grantUser.session -Method GET -Path "/api/v1/auth/current"
Assert-That ($v2.body.data.permissions -contains "system:user:list") "临时权限立即生效（拿到 ROLE_EDITOR 的 user:list）" ""

$tempGrants = Call-Api -Session $adminS -Method GET -Path "/api/v1/users/5/roles/temporary?includeExpired=true"
$tempRoleCodes = @()
foreach ($g in $tempGrants.body.data) { $tempRoleCodes += $g.roleCode }
Assert-That ($tempRoleCodes -contains "ROLE_EDITOR") "临时授权清单里能看到 ROLE_EDITOR" ("清单=" + ($tempRoleCodes -join ","))

# 等待真实到期（不跳过业务规则）
$wait = 27 - [int]((Get-Date) - [datetime]::ParseExact($tempEnd, "yyyy-MM-dd HH:mm:ss", $null)).TotalSeconds
if ($wait -gt 0) { Start-Sleep -Seconds ($wait + 1) }

$expireNow = Call-Api -Session $adminS -Method POST -Path "/api/v1/system/grants/expire"
# ⚠️ 定时任务每 60 秒扫一次，可能已经抢先回收（data=0）。这里只断言"接口可用 + 结果合理"，
#    真正的功能保证由后面三条断言给出：权限消失 / 清单为空 / 时间线有 EXPIRE。
Assert-That ($expireNow.body.code -eq 200 -and $expireNow.body.data -ge 0) "手动触发到期回收（可能已被定时任务提前回收）" ("回收条数=" + $expireNow.body.data)

$v3 = Call-Api -Session $grantUser.session -Method GET -Path "/api/v1/auth/current"
Assert-That (-not ($v3.body.data.permissions -contains "system:user:list")) "到期后临时权限立即消失（缓存已失效）" ""
Assert-That ($v3.body.data.roles -contains "ROLE_AUTHOR") "永久角色 ROLE_AUTHOR 未被误删" ""

$tempAfter = Call-Api -Session $adminS -Method GET -Path "/api/v1/users/5/roles/temporary"
$stillTemp = 0
foreach ($g in $tempAfter.body.data) { if ($g.roleCode -eq "ROLE_EDITOR") { $stillTemp++ } }
Assert-That ($stillTemp -eq 0) "临时授权清单里已无 ROLE_EDITOR" ("条数=" + $tempAfter.body.data.Count)

$tempDetail = Call-Api -Session $adminS -Method GET -Path ("/api/v1/applies/" + $tempId)
$hasExpireLog = $false
foreach ($node in $tempDetail.body.data.timeline) { if ($node.action -eq "EXPIRE") { $hasExpireLog = $true } }
Assert-That $hasExpireLog "工单时间线回写了「到期回收」流水" ""

Start-Sleep -Milliseconds 1200
$expireAgain = Call-Api -Session $adminS -Method POST -Path "/api/v1/system/grants/expire"
Assert-That ($expireAgain.body.data -eq 0) "重复扫描幂等（无可回收时返回 0）" ("data=" + $expireAgain.body.data)

$pastEnd = (Get-Date).AddMinutes(-5).ToString("yyyy-MM-dd HH:mm:ss")
$pastSubmit = Call-Api -Session $grantUser.session -Method POST -Path "/api/v1/applies/temporary" -Body @{
    applyType = 4; roleIds = @(3); reason = "故意填过去的时间"; endTime = $pastEnd
}
Assert-That ($pastSubmit.body.code -eq 400) "到期时间在过去 → 400" ("code=" + $pastSubmit.body.code)

$farEnd = (Get-Date).AddDays(100).ToString("yyyy-MM-dd HH:mm:ss")
$farSubmit = Call-Api -Session $grantUser.session -Method POST -Path "/api/v1/applies/temporary" -Body @{
    applyType = 4; roleIds = @(3); reason = "故意填超长有效期"; endTime = $farEnd
}
Assert-That ($farSubmit.body.code -eq 400) "有效期超过 90 天 → 400" ("code=" + $farSubmit.body.code)

# ---------------------------------------------------------------- 20. 登录审计
Write-Host "`n[20] 登录审计（登录日志）"
$loginLogs = Call-Api -Session $adminS -Method GET -Path "/api/v1/system/login-logs?page=1&size=20&loginStatus=0"
Assert-That ($loginLogs.body.code -eq 200) "可查询登录日志（失败）" ("code=" + $loginLogs.body.code)
$failNames = @()
foreach ($row in $loginLogs.body.data.records) { $failNames += $row.username }
Assert-That ($failNames -contains "auditor") "第 14 组的爆破尝试已落库（auditor 出现在失败记录里）" ("样本=" + ($failNames -join ","))

$okLogs = Call-Api -Session $adminS -Method GET -Path "/api/v1/system/login-logs?page=1&size=20&loginStatus=1"
$okNames = @()
foreach ($row in $okLogs.body.data.records) { $okNames += $row.username }
Assert-That ($okNames -contains "admin") "成功登录也有记录" ("样本=" + ($okNames -join ","))

$filteredByUser = Call-Api -Session $adminS -Method GET -Path "/api/v1/system/login-logs?page=1&size=5&username=viewer"
$allViewer = $true
foreach ($row in $filteredByUser.body.data.records) { if ($row.username -ne "viewer") { $allViewer = $false } }
Assert-That ($allViewer) "按用户名过滤生效" ("条数=" + $filteredByUser.body.data.total)

$recent = Call-Api -Session $adminS -Method GET -Path "/api/v1/system/login-logs/recent?limit=5"
Assert-That ($recent.body.data.Count -le 5 -and $recent.body.data.Count -gt 0) "最近登录记录接口可用" ("条数=" + $recent.body.data.Count)

$denied = Call-Api -Session $grantUser.session -Method GET -Path "/api/v1/system/login-logs"
Assert-That ($denied.status -eq 403) "普通用户看不了登录日志 → 403" ("HTTP=" + $denied.status)

# ---------------------------------------------------------------- 21. 字典
Write-Host "`n[21] 码值字典（前端下拉框/状态标签的唯一来源）"
$dicts = Call-Api -Session $adminS -Method GET -Path "/api/v1/system/dicts"
Assert-That ($dicts.body.code -eq 200) "字典接口可用（登录即可，不额外要权限点）" ("code=" + $dicts.body.code)
Assert-That ($dicts.body.data.applyTypes.Count -eq 4) "工单类型 4 种（含临时授权）" ("数量=" + $dicts.body.data.applyTypes.Count)
$hasTemp = $false
foreach ($t in $dicts.body.data.applyTypes) { if ($t.code -eq 4 -and $t.label -eq "临时授权") { $hasTemp = $true } }
Assert-That $hasTemp "applyType=4 的 label 是「临时授权」" ""
Assert-That ($dicts.body.data.dataScopes.Count -eq 5) "数据权限 5 档" ("数量=" + $dicts.body.data.dataScopes.Count)
Assert-That ($dicts.body.data.applyStatuses.Count -eq 5) "工单状态 5 种" ("数量=" + $dicts.body.data.applyStatuses.Count)

# ---------------------------------------------------------------- 22. 操作日志导出
Write-Host "`n[22] 操作日志：时间筛选 + CSV 导出"
$operPage = Call-Api -Session $adminS -Method GET -Path "/api/v1/system/oper-logs?page=1&size=5&module=用户管理"
Assert-That ($operPage.body.code -eq 200 -and $operPage.body.data.total -ge 1) "按模块筛选操作日志" ("total=" + $operPage.body.data.total)

$today = (Get-Date).ToString("yyyy-MM-dd")
$rangePage = Call-Api -Session $adminS -Method GET -Path ("/api/v1/system/oper-logs?page=1&size=5&beginTime=" + $today + "%2000:00:00&endTime=" + $today + "%2023:59:59")
Assert-That ($rangePage.body.code -eq 200) "时间范围筛选可用（左闭右开）" ("code=" + $rangePage.body.code)

function Call-Raw2 {
    param([object]$Session, [string]$Path)
    $params = @{ Method = 'GET'; Uri = ($Base + $Path); UseBasicParsing = $true }
    if ($Session -ne $null) { $params.WebSession = $Session }
    try { $resp = Invoke-WebRequest @params; return @{ status = [int]$resp.StatusCode; text = [string]$resp.Content } }
    catch { $r = $_.Exception.Response; $rd = New-Object System.IO.StreamReader($r.GetResponseStream(), [System.Text.Encoding]::UTF8); return @{ status = [int]$r.StatusCode; text = $rd.ReadToEnd() } }
}
$operCsv = Call-Raw2 -Session $adminS -Path "/api/v1/system/oper-logs/export?module=用户管理"
$operLines = @($operCsv.text -split "`r`n" | Where-Object { $_ -ne "" })
Assert-That ($operCsv.status -eq 200) "操作日志导出成功" ("HTTP=" + $operCsv.status)
Assert-That ($operLines.Count -ge 2) "导出含表头 + 至少 1 行数据" ("行数=" + $operLines.Count)
Assert-That ($operCsv.text.Contains("模块")) "导出表头为中文" ""

$operDenied = Call-Raw2 -Session $grantUser.session -Path "/api/v1/system/oper-logs/export"
Assert-That ($operDenied.status -eq 403) "无日志权限不能导出 → 403" ("HTTP=" + $operDenied.status)

# ---------------------------------------------------------------- 23. 批量导入
Write-Host "`n[23] 用户批量导入（CSV，部分成功 + 逐行原因）"
$csv = @"
username,password,nickname,deptId,roleIds,status
impuser01,Lab@2026i1,导入甲,101,3,1
impuser02,Lab@2026i2,导入乙,101,,1
impuser03,Lab@2026i3,导入丙,,5;6,1
impuser04,123456,导入丁,,,
badrow,Lab@2026i5
"@
$importResp = Call-Api -Session $adminS -Method POST -Path "/api/v1/users/import" -Body $null
$params = @{
    Method = 'POST'; Uri = ($Base + "/api/v1/users/import"); WebSession = $adminS
    ContentType = 'text/csv; charset=utf-8'; Body = $csv; UseBasicParsing = $true
}
$importResp = Invoke-WebRequest @params
$importBody = $importResp.Content | ConvertFrom-Json
Assert-That ($importBody.code -eq 200) "导入接口返回 200" ("code=" + $importBody.code)
Assert-That ($importBody.data.total -eq 5) "解析出 5 行（表头自动跳过）" ("total=" + $importBody.data.total)
Assert-That ($importBody.data.success -eq 3) "成功 3 行" ("success=" + $importBody.data.success)
Assert-That ($importBody.data.failed -eq 2) "失败 2 行（弱口令 + 列数不足）" ("failed=" + $importBody.data.failed)
$errLines = @()
foreach ($e in $importBody.data.errors) { $errLines += $e.line }
Assert-That ($errLines -contains 5 -and $errLines -contains 6) "失败行号定位到第 5、6 行（含表头行号，方便在 Excel 里定位）" ("行号=" + ($errLines -join ","))

$imported = Call-Api -Session $adminS -Method GET -Path "/api/v1/users?page=1&size=20&username=impuser"
Assert-That ($imported.body.data.total -eq 3) "3 个账号已入库" ("total=" + $imported.body.data.total)
foreach ($u in $imported.body.data.records) {
    $null = Call-Api -Session $adminS -Method DELETE -Path ("/api/v1/users/" + $u.id)
}
$afterClean = Call-Api -Session $adminS -Method GET -Path "/api/v1/users?page=1&size=20&username=impuser"
Assert-That ($afterClean.body.data.total -eq 0) "导入的测试账号已清理" ("total=" + $afterClean.body.data.total)

# ---------------------------------------------------------------- 24. 乐观锁 + 临时授权续期
Write-Host "`n[24] 审批乐观锁与临时授权续期"
$tempEnd2 = (Get-Date).AddSeconds(18).ToString("yyyy-MM-dd HH:mm:ss")
$null = Call-Api -Session $grantUser.session -Method POST -Path "/api/v1/applies/temporary" -Body @{ applyType = 4; roleIds = @(3); reason = "续期演示用"; endTime = $tempEnd2 }
$q2 = Call-Api -Session $adminS -Method GET -Path "/api/v1/applies?page=1&size=5&applyType=4&status=0"
$tempId2 = $q2.body.data.records[0].id
$beforeDetail = Call-Api -Session $adminS -Method GET -Path ("/api/v1/applies/" + $tempId2)
$versionBefore = $beforeDetail.body.data.version

$audit2 = Call-Api -Session $adminS -Method PUT -Path ("/api/v1/applies/" + $tempId2 + "/audit") -Body @{ pass = $true; opinion = "同意" }
Assert-That ($audit2.body.code -eq 200) "审批通过" ("code=" + $audit2.body.code)
$afterDetail = Call-Api -Session $adminS -Method GET -Path ("/api/v1/applies/" + $tempId2)
Assert-That ($afterDetail.body.data.version -gt $versionBefore) "乐观锁版本号已递增（@Version 生效）" ("前=" + $versionBefore + " 后=" + $afterDetail.body.data.version)

$grants2 = Call-Api -Session $adminS -Method GET -Path "/api/v1/users/5/roles/temporary?includeExpired=true"
$grantId = $null
foreach ($g in $grants2.body.data) { if ($g.applyId -eq $tempId2) { $grantId = $g.id } }
Assert-That ($grantId -ne $null) "拿到临时授权记录ID（续期要用）" ""

$renew = Call-Api -Session $grantUser.session -Method POST -Path ("/api/v1/system/grants/" + $grantId + "/renew?days=7")
Assert-That ($renew.body.code -eq 200) "临时授权续期申请已提交（本人发起）" ("code=" + $renew.body.code + " " + $renew.body.data)

$renewList = Call-Api -Session $adminS -Method GET -Path "/api/v1/applies?page=1&size=5&applyType=4&status=0"
$renewId = $renewList.body.data.records[0].id
Assert-That ($renewList.body.data.total -ge 1) "续期工单进入待审批" ("total=" + $renewList.body.data.total)
$renewDetail = Call-Api -Session $adminS -Method GET -Path ("/api/v1/applies/" + $renewId)
Assert-That ($renewDetail.body.data.applyType -eq 4) "续期工单类型为临时授权" ("type=" + $renewDetail.body.data.applyType)
$rejectRenew = Call-Api -Session $adminS -Method PUT -Path ("/api/v1/applies/" + $renewId + "/audit") -Body @{ pass = $false; opinion = "演示结束，驳回续期" }
Assert-That ($rejectRenew.body.code -eq 200) "驳回续期工单（清理现场）" ("code=" + $rejectRenew.body.code)

# 等到原授权到期并回收，保持数据库干净
$wait2 = 19 - [int]((Get-Date) - [datetime]::ParseExact($tempEnd2, "yyyy-MM-dd HH:mm:ss", $null)).TotalSeconds
if ($wait2 -gt 0) { Start-Sleep -Seconds ($wait2 + 1) }
$expire3 = Call-Api -Session $adminS -Method POST -Path "/api/v1/system/grants/expire"
Assert-That ($expire3.body.code -eq 200) "到期回收（清理第 24 组造的授权）" ("回收=" + $expire3.body.data)

# ---------------------------------------------------------------- 25. 异步导出任务中心
Write-Host "`n[25] 异步导出任务中心：提交 → 轮询 → 下载 → 删除"
function Wait-Task {
    param([object]$Session, [int]$TaskId, [int]$MaxSeconds = 25)
    for ($i = 0; $i -lt $MaxSeconds; $i++) {
        $d = Call-Api -Session $Session -Method GET -Path ("/api/v1/export-tasks/" + $TaskId)
        if ($d.body.data.status -in 2, 3) { return $d }
        Start-Sleep -Milliseconds 700
    }
    return (Call-Api -Session $Session -Method GET -Path ("/api/v1/export-tasks/" + $TaskId))
}

$taskSubmit = Call-Api -Session $adminS -Method POST -Path "/api/v1/export-tasks" -Body @{ taskType = 1; taskName = "冒烟-用户导出"; params = @{ status = "1" } }
Assert-That ($taskSubmit.body.code -eq 200) "提交用户导出任务（立即返回任务号）" ("code=" + $taskSubmit.body.code)
Assert-That ($taskSubmit.body.data -like "EX*") "任务号格式 EX+时间戳" ("taskNo=" + $taskSubmit.body.data)

$taskList = Call-Api -Session $adminS -Method GET -Path "/api/v1/export-tasks?page=1&size=5&onlyMine=true"
Assert-That ($taskList.body.data.total -ge 1) "任务列表能看到刚提交的任务" ("total=" + $taskList.body.data.total)
$taskId = $taskList.body.data.records[0].id
$taskRow = $taskList.body.data.records[0]
Assert-That ($taskRow.PSObject.Properties.Name -notcontains "filePath") "列表不返回服务端文件路径（防路径探测）" ""

$finished = Wait-Task -Session $adminS -TaskId $taskId
Assert-That ($finished.body.data.status -eq 2) "任务执行成功（status=2）" ("status=" + $finished.body.data.status + " err=" + $finished.body.data.errorMsg)
Assert-That ($finished.body.data.progress -eq 100) "进度到 100%" ("progress=" + $finished.body.data.progress)
Assert-That ($finished.body.data.totalRows -ge 6) "总行数 >= 6（种子用户）" ("totalRows=" + $finished.body.data.totalRows)
Assert-That ($finished.body.data.downloadable -eq $true) "任务可下载" ""
Assert-That ($finished.body.data.expireTime -ne $null) "设置了文件过期时间" ("expireTime=" + $finished.body.data.expireTime)

function Call-RawFile {
    param([object]$Session, [string]$Path)
    $params = @{ Method = 'GET'; Uri = ($Base + $Path); UseBasicParsing = $true }
    if ($Session -ne $null) { $params.WebSession = $Session }
    try { $resp = Invoke-WebRequest @params; return @{ status = [int]$resp.StatusCode; text = [string]$resp.Content } }
    catch { $r = $_.Exception.Response; $rd = New-Object System.IO.StreamReader($r.GetResponseStream(), [System.Text.Encoding]::UTF8); return @{ status = [int]$r.StatusCode; text = $rd.ReadToEnd() } }
}
$csv = Call-RawFile -Session $adminS -Path ("/api/v1/export-tasks/" + $taskId + "/download")
$csvLines = @($csv.text -split "`r`n" | Where-Object { $_ -ne "" })
Assert-That ($csv.status -eq 200) "下载成功" ("HTTP=" + $csv.status)
Assert-That ($csvLines.Count -eq ($finished.body.data.totalRows + 1)) "下载行数 = 总行数 + 表头" ("行数=" + $csvLines.Count)
Assert-That ($csv.text.Contains("用户名")) "CSV 表头为中文（BOM 生效）" ""

# 越权：别人的任务不能看、不能下
$otherTask = Call-Api -Session $grantUser.session -Method GET -Path ("/api/v1/export-tasks/" + $taskId)
Assert-That ($otherTask.status -eq 403) "他人任务详情 → 403" ("HTTP=" + $otherTask.status)
$otherDownload = Call-RawFile -Session $grantUser.session -Path ("/api/v1/export-tasks/" + $taskId + "/download")
Assert-That ($otherDownload.status -eq 403) "他人任务下载 → 403" ("HTTP=" + $otherDownload.status)

# 无导出权限的用户不能提交
$noPermSubmit = Call-Api -Session $grantUser.session -Method POST -Path "/api/v1/export-tasks" -Body @{ taskType = 1; params = @{} }
Assert-That ($noPermSubmit.status -eq 403) "author 无 system:user:export → 提交被拒 403" ("HTTP=" + $noPermSubmit.status)

# 日志导出任务
$logSubmit = Call-Api -Session $adminS -Method POST -Path "/api/v1/export-tasks" -Body @{ taskType = 2; taskName = "冒烟-日志导出"; params = @{} }
Assert-That ($logSubmit.body.code -eq 200) "提交操作日志导出任务" ("code=" + $logSubmit.body.code)
$logList = Call-Api -Session $adminS -Method GET -Path "/api/v1/export-tasks?page=1&size=5&onlyMine=true"
$logTaskId = $logList.body.data.records[0].id
$logFinished = Wait-Task -Session $adminS -TaskId $logTaskId
Assert-That ($logFinished.body.data.status -eq 2) "日志导出任务成功" ("status=" + $logFinished.body.data.status + " err=" + $logFinished.body.data.errorMsg)
Assert-That ($logFinished.body.data.totalRows -ge 1) "日志导出有数据" ("totalRows=" + $logFinished.body.data.totalRows)

# 删除任务 → 文件不可再下载
$del = Call-Api -Session $adminS -Method DELETE -Path ("/api/v1/export-tasks/" + $taskId)
Assert-That ($del.body.code -eq 200) "删除任务" ("code=" + $del.body.code)
$afterDel = Call-Api -Session $adminS -Method GET -Path ("/api/v1/export-tasks/" + $taskId)
Assert-That ($afterDel.body.code -eq 10003) "删除后查详情 → 10003（不存在）" ("code=" + $afterDel.body.code)
$delDownload = Call-RawFile -Session $adminS -Path ("/api/v1/export-tasks/" + $taskId + "/download")
Assert-That ($delDownload.status -eq 400) "下载已删除的任务 → HTTP 400（不能用 200 让前端把 JSON 存成 csv）" ("HTTP=" + $delDownload.status)
$null = Call-Api -Session $adminS -Method DELETE -Path ("/api/v1/export-tasks/" + $logTaskId)

# 清理接口：删任务时文件已删，所以这里应清 0；再调一次仍为 0（幂等）
$clean1 = Call-Api -Session $adminS -Method POST -Path "/api/v1/export-tasks/cleanup"
Assert-That ($clean1.body.code -eq 200) "手动清理接口可用（过期 + 孤儿文件）" ("清理=" + $clean1.body.data)
Start-Sleep -Milliseconds 600
$clean2 = Call-Api -Session $adminS -Method POST -Path "/api/v1/export-tasks/cleanup"
Assert-That ($clean2.body.data -eq 0) "连续清理幂等（无残留可清）" ("第二次=" + $clean2.body.data)
$cleanDenied = Call-Api -Session $grantUser.session -Method POST -Path "/api/v1/export-tasks/cleanup"
Assert-That ($cleanDenied.status -eq 403) "无 system:export:manage 不能清理 → 403" ("HTTP=" + $cleanDenied.status)

# ---------------------------------------------------------------- 汇总
Write-Host ""
Write-Host "=============================================================" -ForegroundColor Cyan
Write-Host (" 结果：PASS " + $script:pass + " / FAIL " + $script:fail + " / 合计 " + ($script:pass + $script:fail)) -ForegroundColor Cyan
Write-Host "=============================================================" -ForegroundColor Cyan

$failList = $script:results | Where-Object { -not $_.Pass }
if ($failList.Count -gt 0) {
    Write-Host "`n失败明细：" -ForegroundColor Red
    $failList | ForEach-Object { Write-Host ("  - " + $_.Name + "  " + $_.Detail) -ForegroundColor Red }
}
