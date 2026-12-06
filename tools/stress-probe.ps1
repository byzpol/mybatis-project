<#
=============================================================================
 新增功能专项压测（登录锁定 / 弱口令 / 用户导出 / 在线用户 / 防重复提交）
 每个功能多轮、含边界与重复操作，用来验证"跑几遍都稳"而不是"第一次能过"。

 用法（前提：已执行 sql/init.sql 重建库，Tomcat 已启动）：
   powershell -ExecutionPolicy Bypass -File .\tools\stress-probe.ps1
=============================================================================
#>
param([string]$Base = "http://localhost:8080/cms-memberC")

$ErrorActionPreference = 'Stop'
$script:pass = 0
$script:fail = 0
$script:fails = @()

function Check {
    param([bool]$Condition, [string]$Name, [string]$Detail = "")
    if ($Condition) {
        $script:pass++
        Write-Host ("  [PASS] " + $Name) -ForegroundColor Green
    } else {
        $script:fail++
        $script:fails += ($Name + "  " + $Detail)
        Write-Host ("  [FAIL] " + $Name + "  " + $Detail) -ForegroundColor Red
    }
}

function Call-Api {
    param([object]$Session, [string]$Method, [string]$Path, $Body = $null)
    $params = @{ Method = $Method; Uri = ($Base + $Path); ContentType = 'application/json; charset=utf-8'; UseBasicParsing = $true }
    if ($Session -ne $null) { $params.WebSession = $Session }
    if ($Body -ne $null) { $params.Body = ($Body | ConvertTo-Json -Depth 6 -Compress) }
    try {
        $resp = Invoke-WebRequest @params
        $json = $null
        if ($resp.Content) { try { $json = $resp.Content | ConvertFrom-Json } catch { } }
        return @{ status = [int]$resp.StatusCode; body = $json; raw = $resp.Content }
    } catch {
        $r = $_.Exception.Response
        if ($r -ne $null) {
            $reader = New-Object System.IO.StreamReader($r.GetResponseStream(), [System.Text.Encoding]::UTF8)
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
    $s = New-Object Microsoft.PowerShell.Commands.WebRequestSession
    $r = Call-Api -Session $s -Method POST -Path "/api/v1/auth/login" -Body @{ username = $Username; password = $Password }
    return @{ session = $s; response = $r }
}

Write-Host "`n=============================================================" -ForegroundColor Cyan
Write-Host " 新增功能专项压测   Base = $Base" -ForegroundColor Cyan
Write-Host "=============================================================" -ForegroundColor Cyan

$admin = Login -Username "admin"
Check ($admin.response.body.code -eq 200) "admin 登录" ("code=" + $admin.response.body.code)
$adminS = $admin.session
$null = Call-Api -Session $adminS -Method DELETE -Path "/api/v1/system/cache/permissions"

# =========================================================================
# A. 防重复提交：3 轮"同体重复" + 1 轮"异体连发"
# =========================================================================
Write-Host "`n[A] 防重复提交（3 轮重复 + 异体连发）"
for ($round = 1; $round -le 3; $round++) {
    $body = @{ username = ("probeA" + $round); password = "Lab@2026q" + $round; nickname = ("压测A" + $round); roleIds = @() }
    $first = Call-Api -Session $adminS -Method POST -Path "/api/v1/users" -Body $body
    $second = Call-Api -Session $adminS -Method POST -Path "/api/v1/users" -Body $body
    Check ($first.body.code -eq 200) ("第 " + $round + " 轮：首次提交成功") ("code=" + $first.body.code)
    Check ($second.body.code -eq 10002) ("第 " + $round + " 轮：3 秒内重复提交被拦") ("code=" + $second.body.code)
    $null = Call-Api -Session $adminS -Method DELETE -Path ("/api/v1/users/" + $first.body.data)
}

$codes = @()
for ($i = 1; $i -le 3; $i++) {
    $r = Call-Api -Session $adminS -Method POST -Path "/api/v1/users" -Body @{ username = "probeB$i"; password = "Lab@2026b$i"; nickname = "压测B$i"; roleIds = @() }
    $codes += $r.body.code
    if ($r.body.code -eq 200) { $null = Call-Api -Session $adminS -Method DELETE -Path ("/api/v1/users/" + $r.body.data) }
}
Check (($codes | Where-Object { $_ -ne 200 }).Count -eq 0) "连续 3 个不同请求体全部放行（不误拦）" ("codes=" + ($codes -join ","))

# 失败后允许立刻重试：同体第一次 400（参数非法），修正后同体应能成功
$badBody = @{ username = "probeC1"; password = "short"; nickname = "短口令" }
$bad1 = Call-Api -Session $adminS -Method POST -Path "/api/v1/users" -Body $badBody
$bad2 = Call-Api -Session $adminS -Method POST -Path "/api/v1/users" -Body $badBody
Check ($bad1.status -eq 400 -and $bad2.status -eq 400) "参数非法时重复提交仍是 400（未被 10002 掩盖）" ("HTTP=" + $bad1.status + "/" + $bad2.status)

# =========================================================================
# B. 登录失败锁定：2 个完整周期（锁 → 解锁 → 再锁 → 再解锁）
# =========================================================================
Write-Host "`n[B] 登录失败锁定（2 个完整周期）"
for ($cycle = 1; $cycle -le 2; $cycle++) {
    for ($i = 1; $i -le 5; $i++) {
        $null = Login -Username "auditor" -Password ("bad-" + $cycle + "-" + $i)
    }
    $locked = Login -Username "auditor" -Password "123456"
    Check ($locked.response.body.code -eq 13025) ("第 " + $cycle + " 周期：锁定期间正确口令也被拒（13025）") ("code=" + $locked.response.body.code)

    $info = Call-Api -Session $adminS -Method GET -Path "/api/v1/system/login-locks"
    $row = $info.body.data.lockedAccounts | Where-Object { $_.username -eq "auditor" } | Select-Object -First 1
    Check ($row -ne $null) ("第 " + $cycle + " 周期：锁定清单可见 auditor") ""
    if ($row -ne $null) {
        Start-Sleep -Seconds 1
        $info2 = Call-Api -Session $adminS -Method GET -Path "/api/v1/system/login-locks"
        $row2 = $info2.body.data.lockedAccounts | Where-Object { $_.username -eq "auditor" } | Select-Object -First 1
        Check ($row2.remainSeconds -lt $row.remainSeconds) ("第 " + $cycle + " 周期：剩余锁定时间在递减") ($row.remainSeconds.ToString() + " → " + $row2.remainSeconds.ToString())
    }

    $unlock = Call-Api -Session $adminS -Method DELETE -Path "/api/v1/system/login-locks/auditor"
    Check ($unlock.body.data -eq $true) ("第 " + $cycle + " 周期：解锁成功") ("data=" + $unlock.body.data)
    $relogin = Login -Username "auditor"
    Check ($relogin.response.body.code -eq 200) ("第 " + $cycle + " 周期：解锁后可登录") ("code=" + $relogin.response.body.code)
    $null = Call-Api -Session $relogin.session -Method POST -Path "/api/v1/auth/logout"
}
$unlockAgain = Call-Api -Session $adminS -Method DELETE -Path "/api/v1/system/login-locks/auditor"
Check ($unlockAgain.body.data -eq $false) "解锁未锁定的账号返回 false（幂等）" ("data=" + $unlockAgain.body.data)

# =========================================================================
# C. 弱口令校验：同一批用例连跑 2 遍，确认没有状态残留
# =========================================================================
Write-Host "`n[C] 弱口令校验（连跑 2 遍）"
$cases = @(
    @{ u = "wpuser01"; p = "12345678" },
    @{ u = "wpuser02"; p = "abcdefghij" },
    @{ u = "wpuser03"; p = "password1" },
    @{ u = "wpuser04"; p = "wpuser04xx" },
    @{ u = "wpuser05"; p = "aaaaaaaa1" }
)
for ($round = 1; $round -le 2; $round++) {
    $ok = $true
    foreach ($c in $cases) {
        $r = Call-Api -Session $adminS -Method POST -Path "/api/v1/users" -Body @{ username = $c.u; password = $c.p; nickname = "弱口令"; roleIds = @() }
        if ($r.body.code -ne 13026) {
            $ok = $false
            Write-Host ("    未拦截：" + $c.p + " → " + $r.body.code) -ForegroundColor Yellow
            # 万一被放行，立刻清理，避免污染后续导出断言
            if ($r.body.code -eq 200) { $null = Call-Api -Session $adminS -Method DELETE -Path ("/api/v1/users/" + $r.body.data) }
        }
    }
    Check $ok ("第 " + $round + " 遍：5 个弱口令全部被拒（13026）") ""
}

# =========================================================================
# D. 用户导出：3 次连导 + 条件导出 + 中文与公式注入
# =========================================================================
Write-Host "`n[D] 用户导出（3 次连导 + 条件过滤）"
$exportParams = @{ Method = 'GET'; Uri = ($Base + "/api/v1/users/export"); UseBasicParsing = $true; WebSession = $adminS }
$sizes = @()
$lineCounts = @()
for ($i = 1; $i -le 3; $i++) {
    $r = Invoke-WebRequest @exportParams
    $sizes += $r.Content.Length
    $lineCounts += @($r.Content -split "`r`n" | Where-Object { $_ -ne "" }).Count
}
Check (($sizes | Select-Object -Unique).Count -eq 1) "连续 3 次导出内容长度一致" ("sizes=" + ($sizes -join ","))
$totalUsers = (Call-Api -Session $adminS -Method GET -Path "/api/v1/users?page=1&size=1").body.data.total
Check ($lineCounts[0] -eq ($totalUsers + 1)) "导出行数 = 列表总数 + 1 行表头（与列表口径一致）" ("导出行数=" + ($lineCounts -join ",") + " 列表总数=" + $totalUsers)
Check ($r.Content.Contains("用户ID")) "表头为中文且未乱码" ""

$filtered = Invoke-WebRequest -Method GET -Uri ($Base + "/api/v1/users/export?username=admin") -UseBasicParsing -WebSession $adminS
$filteredLines = @($filtered.Content -split "`r`n" | Where-Object { $_ -ne "" })
Check ($filteredLines.Count -eq 2) "按条件导出（username=admin）只出 1 条" ("行数=" + $filteredLines.Count)

# 公式注入：先建一个昵称以 = 开头的用户，导出后该单元格应被前置单引号
$inject = Call-Api -Session $adminS -Method POST -Path "/api/v1/users" -Body @{ username = "probeX1"; password = "Lab@2026xx"; nickname = "=HYPERLINK(1)"; roleIds = @() }
if ($inject.body.code -eq 200) {
    $injExport = Invoke-WebRequest @exportParams
    Check ($injExport.Content.Contains("'=HYPERLINK")) "导出对公式注入做了转义（前置单引号）" ""
    $null = Call-Api -Session $adminS -Method DELETE -Path ("/api/v1/users/" + $inject.body.data)
} else {
    Check $false "公式注入用例：建号失败" ("code=" + $inject.body.code)
}

# =========================================================================
# E. 在线用户：踢不存在 / 踢两次 / 踢自己 / 禁用即踢
# =========================================================================
Write-Host "`n[E] 在线用户与强制下线（重复与边界）"
$editorLogin = Login -Username "editor"
Check ($editorLogin.response.body.code -eq 200) "editor 登录，产生一个在线会话" ("code=" + $editorLogin.response.body.code)

$list = Call-Api -Session $adminS -Method GET -Path "/api/v1/system/online-users"
$editorRow = $list.body.data | Where-Object { $_.username -eq "editor" } | Select-Object -First 1
Check ($editorRow -ne $null) "在线列表中能找到 editor" ""

$kickMissing = Call-Api -Session $adminS -Method DELETE -Path "/api/v1/system/online-users/NO_SUCH_SESSION"
Check ($kickMissing.status -eq 200 -and $kickMissing.body.data -eq $false) "踢不存在的会话：返回 false 且不报错" ("status=" + $kickMissing.status + " data=" + $kickMissing.body.data)

if ($editorRow -ne $null) {
    $kick1 = Call-Api -Session $adminS -Method DELETE -Path ("/api/v1/system/online-users/" + $editorRow.sessionId)
    $kick2 = Call-Api -Session $adminS -Method DELETE -Path ("/api/v1/system/online-users/" + $editorRow.sessionId)
    Check ($kick1.body.data -eq $true) "第一次踢 editor 成功" ("data=" + $kick1.body.data)
    Check ($kick2.body.data -eq $false) "第二次踢同一会话：已不在线（幂等）" ("data=" + $kick2.body.data)
    $editorAfter = Call-Api -Session $editorLogin.session -Method GET -Path "/api/v1/auth/current"
    Check ($editorAfter.status -eq 401) "被踢后 editor 访问 → 401" ("HTTP=" + $editorAfter.status)
}

$myRow = (Call-Api -Session $adminS -Method GET -Path "/api/v1/system/online-users").body.data | Where-Object { $_.current -eq $true } | Select-Object -First 1
Check ($myRow -ne $null) "自己那条记录带 current=true（前端据此禁用自杀按钮）" ""
if ($myRow -ne $null) {
    $selfKick = Call-Api -Session $adminS -Method DELETE -Path ("/api/v1/system/online-users/" + $myRow.sessionId)
    Check ($selfKick.body.data -eq $true) "管理员可以踢掉自己（接口层不特殊对待，前端负责隐藏按钮）" ("data=" + $selfKick.body.data)
    $afterSelfKick = Call-Api -Session $adminS -Method GET -Path "/api/v1/auth/current"
    Check ($afterSelfKick.status -eq 401) "踢自己后原会话立即 401" ("HTTP=" + $afterSelfKick.status)
    $admin = Login -Username "admin"
    $adminS = $admin.session
    Check ($admin.response.body.code -eq 200) "重新登录 admin 可继续操作" ("code=" + $admin.response.body.code)
}

# =========================================================================
# F. 临时授权：2 轮"提交 → 审批 → 到期 → 回收"，外加时间窗边界
# =========================================================================
Write-Host "`n[F] 临时授权（2 轮完整生命周期 + 边界）"
$grantSession = (Login -Username "author").session

for ($round = 1; $round -le 2; $round++) {
    $end = (Get-Date).AddSeconds(14).ToString("yyyy-MM-dd HH:mm:ss")
    $submit = Call-Api -Session $grantSession -Method POST -Path "/api/v1/applies/temporary" -Body @{
        applyType = 4; roleIds = @(3); reason = ("压测临时授权第 " + $round + " 轮"); endTime = $end
    }
    Check ($submit.body.code -eq 200) ("第 " + $round + " 轮：提交临时授权") ("code=" + $submit.body.code)
    if ($submit.body.code -ne 200) { continue }

    $queue = Call-Api -Session $adminS -Method GET -Path "/api/v1/applies?page=1&size=5&applyType=4&status=0"
    $applyId = $queue.body.data.records[0].id
    $audit = Call-Api -Session $adminS -Method PUT -Path ("/api/v1/applies/" + $applyId + "/audit") -Body @{ pass = $true; opinion = "同意" }
    Check ($audit.body.code -eq 200) ("第 " + $round + " 轮：审批通过") ("code=" + $audit.body.code)

    $afterGrant = Call-Api -Session $grantSession -Method GET -Path "/api/v1/auth/current"
    Check ($afterGrant.body.data.permissions -contains "system:user:list") ("第 " + $round + " 轮：临时权限立即生效") ""

    $remain = [int]((Get-Date) - [datetime]::ParseExact($end, "yyyy-MM-dd HH:mm:ss", $null)).TotalSeconds
    Start-Sleep -Seconds ([Math]::Max(1, -$remain + 1))

    $expire = Call-Api -Session $adminS -Method POST -Path "/api/v1/system/grants/expire"
    # 定时任务每 60 秒也会扫一次，可能抢先回收（data=0）；真正的保证是下一行"权限消失"
    Check ($expire.body.code -eq 200 -and $expire.body.data -ge 0) ("第 " + $round + " 轮：触发回收（可能已被定时任务提前回收）") ("data=" + $expire.body.data)
    $afterExpire = Call-Api -Session $grantSession -Method GET -Path "/api/v1/auth/current"
    Check (-not ($afterExpire.body.data.permissions -contains "system:user:list")) ("第 " + $round + " 轮：到期后权限消失") ""
    Start-Sleep -Milliseconds 1100
}

# 边界：过去时间 / 超长有效期 / 到期早于生效
$badCases = @(
    @{ name = "过去时间"; end = (Get-Date).AddMinutes(-1).ToString("yyyy-MM-dd HH:mm:ss") },
    @{ name = "超长 100 天"; end = (Get-Date).AddDays(100).ToString("yyyy-MM-dd HH:mm:ss") }
)
foreach ($c in $badCases) {
    $r = Call-Api -Session $grantSession -Method POST -Path "/api/v1/applies/temporary" -Body @{
        applyType = 4; roleIds = @(3); reason = "边界用例"; endTime = $c.end
    }
    Check ($r.status -eq 400) ("边界：" + $c.name + " → 400") ("HTTP=" + $r.status + " code=" + $r.body.code)
}

$startFuture = (Get-Date).AddDays(1).ToString("yyyy-MM-dd HH:mm:ss")
$endBeforeStart = (Get-Date).AddHours(1).ToString("yyyy-MM-dd HH:mm:ss")
$r2 = Call-Api -Session $grantSession -Method POST -Path "/api/v1/applies/temporary" -Body @{
    applyType = 4; roleIds = @(3); reason = "到期早于生效"; startTime = $startFuture; endTime = $endBeforeStart
}
Check ($r2.status -eq 400) "边界：到期早于生效 → 400" ("HTTP=" + $r2.status + " code=" + $r2.body.code)

# =========================================================================
# G. 新增运维能力：批量导入 / 字典 / 登录审计 / 乐观锁版本
# =========================================================================
Write-Host "`n[G] 导入、字典、登录审计、乐观锁"

# G1. 批量导入 2 轮（每轮 2 行，导入后立即清理）
for ($round = 1; $round -le 2; $round++) {
    $csv = "username,password,nickname`npround" + $round + "a,Lab@2026p" + $round + ",压测甲" + $round + "`npround" + $round + "b,Lab@2026p" + $round + ",压测乙" + $round
    $params = @{
        Method = 'POST'; Uri = ($Base + "/api/v1/users/import"); WebSession = $adminS
        ContentType = 'text/csv; charset=utf-8'; Body = $csv; UseBasicParsing = $true
    }
    $resp = Invoke-WebRequest @params
    $body = $resp.Content | ConvertFrom-Json
    Check ($body.code -eq 200 -and $body.data.success -eq 2) ("第 " + $round + " 轮：导入 2 行成功") ("success=" + $body.data.success + " failed=" + $body.data.failed)
    $list = Call-Api -Session $adminS -Method GET -Path "/api/v1/users?page=1&size=10&username=pround$round"
    Check ($list.body.data.total -eq 2) ("第 " + $round + " 轮：库里确有 2 个账号") ("total=" + $list.body.data.total)
    foreach ($u in $list.body.data.records) { $null = Call-Api -Session $adminS -Method DELETE -Path ("/api/v1/users/" + $u.id) }
    $after = Call-Api -Session $adminS -Method GET -Path "/api/v1/users?page=1&size=10&username=pround$round"
    Check ($after.body.data.total -eq 0) ("第 " + $round + " 轮：清理干净") ("total=" + $after.body.data.total)
}

# G2. 字典两次调用一致（枚举是唯一真相来源，不应该抖动）
$d1 = Call-Api -Session $adminS -Method GET -Path "/api/v1/system/dicts"
$d2 = Call-Api -Session $adminS -Method GET -Path "/api/v1/system/dicts"
Check ($d1.body.data.applyTypes.Count -eq $d2.body.data.applyTypes.Count) "字典两次调用一致" ("A=" + $d1.body.data.applyTypes.Count + " B=" + $d2.body.data.applyTypes.Count)
Check ($d1.body.data.applyTypes.Count -eq 4) "字典覆盖 4 种工单类型" ("数量=" + $d1.body.data.applyTypes.Count)

# G3. 登录审计：制造 1 次失败登录，登录日志计数应 +1
$before = (Call-Api -Session $adminS -Method GET -Path "/api/v1/system/login-logs?page=1&size=1&loginStatus=0").body.data.total
$null = Login -Username "auditor" -Password "wrong-for-probe"
$afterLog = (Call-Api -Session $adminS -Method GET -Path "/api/v1/system/login-logs?page=1&size=1&loginStatus=0").body.data.total
Check ($afterLog -eq ($before + 1)) "失败登录被记录（计数 +1）" ("前=" + $before + " 后=" + $afterLog)
$unlock2 = Call-Api -Session $adminS -Method DELETE -Path "/api/v1/system/login-locks/auditor"
Check ($unlock2.status -eq 200) "顺手清掉 auditor 的失败计数（保持可重复）" ("HTTP=" + $unlock2.status)

# G4. 乐观锁：连续 2 次"审批"版本号单调递增
$grantSession2 = (Login -Username "author").session
for ($round = 1; $round -le 2; $round++) {
    $end = (Get-Date).AddSeconds(13).ToString("yyyy-MM-dd HH:mm:ss")
    $null = Call-Api -Session $grantSession2 -Method POST -Path "/api/v1/applies/temporary" -Body @{ applyType = 4; roleIds = @(3); reason = ("乐观锁压测 " + $round); endTime = $end }
    $q = Call-Api -Session $adminS -Method GET -Path "/api/v1/applies?page=1&size=5&applyType=4&status=0"
    $tid = $q.body.data.records[0].id
    $v1 = (Call-Api -Session $adminS -Method GET -Path ("/api/v1/applies/" + $tid)).body.data.version
    $null = Call-Api -Session $adminS -Method PUT -Path ("/api/v1/applies/" + $tid + "/audit") -Body @{ pass = $true; opinion = "同意" }
    $v2 = (Call-Api -Session $adminS -Method GET -Path ("/api/v1/applies/" + $tid)).body.data.version
    Check ($v2 -gt $v1) ("第 " + $round + " 轮：审批后 version 递增") ("前=" + $v1 + " 后=" + $v2)
    $reAudit = Call-Api -Session $adminS -Method PUT -Path ("/api/v1/applies/" + $tid + "/audit") -Body @{ pass = $true; opinion = "再批一次" }
    Check (($reAudit.body.code -eq 13012) -or ($reAudit.body.code -eq 13008)) ("第 " + $round + " 轮：重复审批被拦（状态机或乐观锁）") ("code=" + $reAudit.body.code)
    # 立刻触发回收，避免遗留
    $remain = [int]((Get-Date) - [datetime]::ParseExact($end, "yyyy-MM-dd HH:mm:ss", $null)).TotalSeconds
    Start-Sleep -Seconds ([Math]::Max(1, -$remain + 1))
    $null = Call-Api -Session $adminS -Method POST -Path "/api/v1/system/grants/expire"
    Start-Sleep -Milliseconds 1100
}

# =========================================================================
# H. 异步导出任务：连提 3 个任务、文件一致、越权与清理
# =========================================================================
Write-Host "`n[H] 异步导出任务（并发提交 + 结果一致）"
$taskIds = @()
for ($round = 1; $round -le 3; $round++) {
    $r = Call-Api -Session $adminS -Method POST -Path "/api/v1/export-tasks" -Body @{ taskType = 1; taskName = ("压测导出 " + $round); params = @{} }
    Check ($r.body.code -eq 200) ("第 " + $round + " 个任务提交成功") ("code=" + $r.body.code)
    $list = Call-Api -Session $adminS -Method GET -Path "/api/v1/export-tasks?page=1&size=5&onlyMine=true"
    $taskIds += $list.body.data.records[0].id
}

# 等三个任务都结束
$results = @()
foreach ($tid in $taskIds) {
    $done = $null
    for ($i = 0; $i -lt 25; $i++) {
        $d = Call-Api -Session $adminS -Method GET -Path ("/api/v1/export-tasks/" + $tid)
        if ($d.body.data.status -in 2, 3) { $done = $d; break }
        Start-Sleep -Milliseconds 700
    }
    $results += $done
}
$allSuccess = $true
foreach ($d in $results) { if ($d -eq $null -or $d.body.data.status -ne 2) { $allSuccess = $false } }
Check $allSuccess "3 个任务全部成功" (($results | ForEach-Object { $_.body.data.status }) -join ",")

$sizes = @()
foreach ($tid in $taskIds) {
    $f = Call-Api -Session $adminS -Method GET -Path ("/api/v1/export-tasks/" + $tid)
    $sizes += $f.body.data.fileSize
}
Check (($sizes | Select-Object -Unique).Count -eq 1) "相同条件导出文件大小一致" ("sizes=" + ($sizes -join ","))

# 重复下载内容一致
$p1 = @{ Method='GET'; Uri=($Base + "/api/v1/export-tasks/" + $taskIds[0] + "/download"); UseBasicParsing=$true; WebSession=$adminS }
$d1 = (Invoke-WebRequest @p1).Content
$d2 = (Invoke-WebRequest @p1).Content
Check ($d1.Length -eq $d2.Length) "重复下载内容长度一致（文件未被重复生成）" ("len=" + $d1.Length)

# 越权：author 不能下别人的任务
$denied = 0
try {
    $p2 = @{ Method='GET'; Uri=($Base + "/api/v1/export-tasks/" + $taskIds[0] + "/download"); UseBasicParsing=$true; WebSession=$grantSession }
    $null = Invoke-WebRequest @p2
} catch { $denied = [int]$_.Exception.Response.StatusCode }
Check ($denied -eq 403) "他人下载被拒（403）" ("HTTP=" + $denied)

# 清理
foreach ($tid in $taskIds) { $null = Call-Api -Session $adminS -Method DELETE -Path ("/api/v1/export-tasks/" + $tid) }
$left = Call-Api -Session $adminS -Method GET -Path "/api/v1/export-tasks?page=1&size=50&onlyMine=true"
Check ($left.body.data.total -eq 0) "任务已清理干净" ("剩余=" + $left.body.data.total)

Write-Host "`n=============================================================" -ForegroundColor Cyan
Write-Host (" 压测结果：PASS " + $script:pass + " / FAIL " + $script:fail + " / 合计 " + ($script:pass + $script:fail)) -ForegroundColor Cyan
Write-Host "=============================================================" -ForegroundColor Cyan
if ($script:fail -gt 0) {
    Write-Host "`n失败明细：" -ForegroundColor Red
    $script:fails | ForEach-Object { Write-Host ("  - " + $_) -ForegroundColor Red }
}
