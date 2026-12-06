<#
.SYNOPSIS
    合并后主工程 · 边界与并发巡检：重复提交 / 会话踢人 / 排序注入 / CSV 公式注入 /
    临时授权上下限 / 导出队列并发 / 导入行数上限 / 重复轮次的幂等性。

.DESCRIPTION
    前三组脚本（merged-verify / merged-functional-perm / merged-functional-site）验的是
    "功能点对不对"。这一组专门压"边角与并发"——这些地方最容易出"平时看不出、出事很贵"的 bug：
      · 同一请求连打两次（@RepeatSubmit 应该只放行一次）
      · 管理员把某人踢下线后，那个会话还能不能继续用
      · sortField 传 SQL 片段会被拦住吗
      · 导出 CSV 里以 = + - @ 开头的内容会不会被 Excel 当公式执行
      · 临时授权的 10 秒 / 90 天下限上限
      · 并发提交多个导出任务，队列满了会怎样
      · 导入超过 500 行会怎样
      · 同一套脚本连跑两轮，第二轮还绿吗（幂等性）

    ⚠️ 会改数据。跑完请重建库。
#>
param(
    [string]$BaseUrl = 'http://localhost:8080/cms-mis',
    [string]$OutputFile = 'tools/merged-functional-edge-output.txt',
    [int]$Round = 1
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
    # 500 行批量导入要逐行 BCrypt 加密，实测 30 秒以上（504 行的库级测试踩过超时），这里放宽到 180 秒
    $req.Timeout = 180000
    $req.ReadWriteTimeout = 180000
    $req.UserAgent = 'merged-edge/1.0'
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
    if ($d -is [array]) { return @($d) }
    if ($d.PSObject.Properties.Name -contains 'records' -and $null -ne $d.records) { return @($d.records) }
    return @($d)
}
function Login([string]$u, [string]$p) {
    $s = New-Session
    $r = Invoke-Api -Method POST -Path '/api/v1/auth/login' -Body @{ username = $u; password = $p } -Session $s
    return [pscustomobject]@{ Session = $s; Result = $r }
}
function Stamp { return (Get-Date -Format 'HHmmss') + $Round }

Write-Log ''
Write-Log '=========================================================='
Write-Log (' 边界与并发巡检（第 ' + $Round + ' 轮）  ' + $BaseUrl)
Write-Log (' 时间 ' + (Get-Date -Format 'yyyy-MM-dd HH:mm:ss'))
Write-Log '=========================================================='

$admin = Login 'admin' '123456'
$adminS = $admin.Session
Check '管理员登录' ((Get-Code $admin.Result) -eq 200) ''
$author = Login 'author' '123456'; $authorS = $author.Session
$viewer = Login 'viewer' '123456'; $viewerS = $viewer.Session
$sfx = Stamp

# ---------- 一、重复提交 ----------
Write-Log ''
Write-Log '【一】@RepeatSubmit：同一请求连打两次只应放行一次（默认 3 秒）'
$roleCodeEdge = 'ROLE_ED' + ((([char[]]('EDGE' + $sfx)) | Where-Object { $_ -match '[A-Za-z]' }) -join '').ToUpper()
$body = @{ roleCode = $roleCodeEdge; roleName = '重复提交测试'; dataScope = 5; sort = 98; status = 1 }
$r1 = Invoke-Api -Method POST -Path '/api/v1/roles' -Session $adminS -Body $body
$r2 = Invoke-Api -Method POST -Path '/api/v1/roles' -Session $adminS -Body $body
$c1 = Get-Code $r1; $c2 = Get-Code $r2
Check '第一次提交成功' ($c1 -eq 200) ("code=" + $c1)
Check '紧接着的第二次被拦（10002 重复提交 或 10004 已存在）' (@(10002, 10004) -contains $c2) ("code=" + $c2 + " msg=" + (Get-Msg $r2))
Check '第二次确实没建成第二个角色' ($c2 -ne 200) ("code=" + $c2)

# ---------- 二、会话管理：踢人 ----------
Write-Log ''
Write-Log '【二】在线会话管理：管理员踢掉某人后，那个会话应立即失效'
# 用专属账号：同名账号可能同时有多个会话，按用户名挑 sessionId 会踢错人（第一版就这么错的）
$victimUser = 'kick' + $sfx.ToLower()
Invoke-Api -Method POST -Path '/api/v1/users' -Session $adminS -Body @{ username = $victimUser; password = 'Qm7#vLp2Rt9'; nickname = '踢人测试'; status = 1; deptId = 101 } | Out-Null
$victim = Login $victimUser 'Qm7#vLp2Rt9'
$victimS = $victim.Session
Check '受害者先能正常访问' ((Get-Code (Invoke-Api -Path '/api/v1/auth/current' -Session $victimS)) -eq 200) ''

$online = Get-Rows (Invoke-Api -Path '/api/v1/system/online-users' -Session $adminS)
$vsid = $null
foreach ($o in $online) { if ($o.username -eq $victimUser) { $vsid = $o.sessionId } }
Check '在线列表里能找到该会话' ($null -ne $vsid) ("sessionId=" + $vsid + " 在线 " + $online.Count + " 个")
if ($vsid) {
    $kick = Invoke-Api -Method DELETE -Path ('/api/v1/system/online-users/' + $vsid) -Session $adminS
    Check '踢下线接口返回成功' ((Get-Code $kick) -eq 200) ("code=" + (Get-Code $kick) + " msg=" + (Get-Msg $kick))
    Start-Sleep -Milliseconds 500
    $after = Invoke-Api -Path '/api/v1/auth/current' -Session $victimS
    Check '被踢的会话后续请求失效（401）' ($after.Status -eq 401 -or (Get-Code $after) -eq 401) ("http=" + $after.Status + " code=" + (Get-Code $after))
}

# ---------- 三、排序参数注入 ----------
Write-Log ''
Write-Log '【三】分页排序参数：SQL 片段必须被白名单挡住'
$inj1 = Invoke-Api -Path ('/api/v1/users?page=1&size=5&sortField=' + [uri]::EscapeDataString('create_time; drop table cms_article')) -Session $adminS
Check 'sortField 带 SQL 片段被拒（400）' (@(400, 10000) -contains (Get-Code $inj1)) ("code=" + (Get-Code $inj1) + " msg=" + (Get-Msg $inj1))
$inj2 = Invoke-Api -Path '/api/v1/users?page=1&size=5&sortField=id&sortOrder=desc%2C(SELECT%201)' -Session $adminS
Check 'sortOrder 非法值回退默认（文档口径：非法值归 desc）' ((Get-Code $inj2) -eq 200) ("code=" + (Get-Code $inj2))
$okSort = Invoke-Api -Path '/api/v1/users?page=1&size=5&sortField=id&sortOrder=asc' -Session $adminS
Check '合法排序字段正常返回' ((Get-Code $okSort) -eq 200) ("code=" + (Get-Code $okSort))
$badCol = Invoke-Api -Path '/api/v1/users?page=1&size=5&sortField=not_a_column' -Session $adminS
Check '不存在的列名给出明确错误（非 500）' ((Get-Code $badCol) -ne 200 -and (Get-Code $badCol) -ne $null) ("code=" + (Get-Code $badCol))

# ---------- 四、CSV 公式注入 ----------
Write-Log ''
Write-Log '【四】导出 CSV 的公式注入转义（= + - @ 开头要前缀单引号）'
$injectUser = 'xls' + $sfx.ToLower()
$mk = Invoke-Api -Method POST -Path '/api/v1/users' -Session $adminS -Body @{
    username = $injectUser; password = 'Qm7#vLp2Rt9'; nickname = '=HYPERLINK("http://evil.test","x")'; status = 1; deptId = 101
}
Check '建一个昵称是公式的账号' ((Get-Code $mk) -eq 200) ("code=" + (Get-Code $mk) + " msg=" + (Get-Msg $mk))
$csvPath = Join-Path $env:TEMP ('edge-' + $sfx + '.csv')
$dl = Invoke-Api -Path ('/api/v1/users/export?username=' + $injectUser) -Session $adminS -OutFile $csvPath
Check '导出 CSV' ($dl.Status -eq 200 -and $dl.Bytes -gt 50) ("字节=" + $dl.Bytes)
if (Test-Path $csvPath) {
    $text = [System.IO.File]::ReadAllText($csvPath, [System.Text.Encoding]::UTF8)
    $escaped = ($text -match "'=HYPERLINK" -or $text -match '"''=HYPERLINK')
    $raw = $text -match '(?<![''"])' + '=HYPERLINK'
    Check '公式内容被前置单引号转义' ($escaped -and -not $raw) ("转义=" + $escaped + " 未转义=" + $raw)
    Remove-Item $csvPath -Force -ErrorAction SilentlyContinue
}

# ---------- 五、临时授权上下限 ----------
Write-Log ''
Write-Log '【五】临时授权有效期上下限（min 10 秒 / max 90 天）'
# 反复跑同一个库时，上一轮留下的"待处理工单"会让 13014 去重直接拒掉新申请 ——
# 脚本要能连跑多轮，就得自己先收尾（申请人撤销自己的待处理工单）。
$minePending = Get-Rows (Invoke-Api -Path '/api/v1/applies/my?page=1&size=50' -Session $authorS)
$cancelled = 0
foreach ($row in $minePending) {
    if ($row.status -eq 0 -or $row.status -eq 1) {
        $c = Invoke-Api -Method PUT -Path ('/api/v1/applies/' + $row.id + '/cancel') -Session $authorS
        if ((Get-Code $c) -eq 200) { $cancelled++ }
    }
}
Write-Log ('  （清掉上一轮遗留的待处理工单 ' + $cancelled + ' 条）')

$fmt = 'yyyy-MM-dd HH:mm:ss'
$now = Get-Date
$tooShort = Invoke-Api -Method POST -Path '/api/v1/applies/temporary' -Session $authorS -Body @{
    applyType = 4; targetRoleId = 5; startTime = $now.ToString($fmt); endTime = $now.AddSeconds(3).ToString($fmt); reason = 'edge：太短'
}
Check '有效期 3 秒被拒（400）' ((Get-Code $tooShort) -eq 400) ("code=" + (Get-Code $tooShort) + " msg=" + (Get-Msg $tooShort))
$tooLong = Invoke-Api -Method POST -Path '/api/v1/applies/temporary' -Session $authorS -Body @{
    applyType = 4; targetRoleId = 5; startTime = $now.ToString($fmt); endTime = $now.AddDays(200).ToString($fmt); reason = 'edge：太长'
}
Check '有效期 200 天被拒（400）' ((Get-Code $tooLong) -eq 400) ("code=" + (Get-Code $tooLong) + " msg=" + (Get-Msg $tooLong))
$backward = Invoke-Api -Method POST -Path '/api/v1/applies/temporary' -Session $authorS -Body @{
    applyType = 4; targetRoleId = 5; startTime = $now.ToString($fmt); endTime = $now.AddSeconds(-60).ToString($fmt); reason = 'edge：时间倒挂'
}
Check '结束早于开始被拒（400）' ((Get-Code $backward) -eq 400) ("code=" + (Get-Code $backward))
$okWindow = Invoke-Api -Method POST -Path '/api/v1/applies/temporary' -Session $authorS -Body @{
    applyType = 4; targetRoleId = 5; startTime = $now.ToString($fmt); endTime = $now.AddMinutes(5).ToString($fmt); reason = 'edge：合法 5 分钟'
}
Check '合法窗口（5 分钟）能提交' ((Get-Code $okWindow) -eq 200) ("code=" + (Get-Code $okWindow) + " msg=" + (Get-Msg $okWindow))

# ---------- 六、审批的权限边界 ----------
Write-Log ''
Write-Log '【六】审批动作的权限边界（给自己 / 给超管 / 不存在的工单）'
$selfApply = Invoke-Api -Method POST -Path '/api/v1/applies/role' -Session $adminS -Body @{ applyType = 1; targetRoleId = 5; reason = 'edge：给自己申请' }
Check '自己给自己提工单：提交允许，拦截在审批自己那一步' ((Get-Code $selfApply) -eq 200 -or @(13009, 13014) -contains (Get-Code $selfApply)) ("code=" + (Get-Code $selfApply) + " msg=" + (Get-Msg $selfApply))
$toAdmin = Invoke-Api -Method POST -Path '/api/v1/applies/role' -Session $authorS -Body @{ applyType = 1; targetRoleId = 4; reason = 'edge：申请超管角色' }
Check '申请超管角色被拒（13010，加锁后）' ((Get-Code $toAdmin) -eq 13010) ("code=" + (Get-Code $toAdmin) + " msg=" + (Get-Msg $toAdmin))
$noApply = Invoke-Api -Method PUT -Path '/api/v1/applies/99999999/audit' -Session $adminS -Body @{ pass = $true; opinion = 'x' }
Check '审批不存在的工单返回业务码（13011）' ((Get-Code $noApply) -eq 13011) ("code=" + (Get-Code $noApply))
$noClaim = Invoke-Api -Method PUT -Path '/api/v1/applies/99999999/claim' -Session $adminS
Check '领取不存在的工单返回业务码（13011）' ((Get-Code $noClaim) -eq 13011) ("code=" + (Get-Code $noClaim))
$noRenew = Invoke-Api -Method POST -Path '/api/v1/system/grants/99999999/renew' -Session $adminS -Body @{ startTime = $now.ToString($fmt); endTime = $now.AddMinutes(10).ToString($fmt) }
Check '续期不存在的临时授权返回业务码（13027/13011）' (@(13027, 13011, 400) -contains (Get-Code $noRenew)) ("code=" + (Get-Code $noRenew) + " msg=" + (Get-Msg $noRenew))

# ---------- 七、导出队列并发 ----------
Write-Log ''
Write-Log '【七】导出任务并发：同时提交 5 个，全部最终成功或给出明确拒绝'
$taskNos = @()
for ($i = 1; $i -le 5; $i++) {
    $sub = Invoke-Api -Method POST -Path '/api/v1/export-tasks' -Session $adminS -Body @{ taskType = 1; taskName = ('edge-并发-' + $i + '-' + $sfx) }
    $code = Get-Code $sub
    if ($code -eq 200) { $taskNos += [string](Get-Data $sub) }
    else { Write-Log ('    第 ' + $i + ' 个被拒：code=' + $code + ' ' + (Get-Msg $sub)) }
}
Check '至少提交成功 4 个' ($taskNos.Count -ge 4) ("成功 " + $taskNos.Count + " / 5")

$finished = 0
$deadline = (Get-Date).AddSeconds(30)
while ((Get-Date) -lt $deadline -and $finished -lt $taskNos.Count) {
    Start-Sleep -Milliseconds 800
    $rows = Get-Rows (Invoke-Api -Path '/api/v1/export-tasks?page=1&size=20' -Session $adminS)
    $finished = @($rows | Where-Object { $taskNos -contains $_.taskNo -and $_.status -eq 2 }).Count
}
Check '并发任务全部跑完（status=2）' ($finished -eq $taskNos.Count) ("完成 " + $finished + " / " + $taskNos.Count)

# ---------- 八、导入行数上限 ----------
Write-Log ''
Write-Log '【八】批量导入的极端输入（超上限 / 引号 / 空行）'
$rowsCsv = @('username,password,nickname')
for ($i = 1; $i -le 505; $i++) { $rowsCsv += ('bulk' + $sfx + '_' + $i + ',Qm7#vLp2Rt9,批量' + $i) }
$big = Invoke-Api -Method POST -Path '/api/v1/users/import' -Session $adminS -RawBody ($rowsCsv -join "`r`n") -ContentType 'text/csv; charset=utf-8'
$bigData = Get-Data $big
Check '超过 500 行被截断并给出提示' ((Get-Code $big) -eq 200 -and $bigData.total -le 500) ("code=" + (Get-Code $big) + " total=" + $bigData.total + " msg=" + (Get-Msg $big))
$errText = if ($bigData.errors) { (@($bigData.errors) | ForEach-Object { $_.reason }) -join '|' } else { '' }
Check '提示里有"超过单次导入上限"' ($errText -match '上限') ("提示=" + $errText.Substring(0, [Math]::Min(60, $errText.Length)))

$quoteCsv = "username,password,nickname`r`n'q" + $sfx + ",Qm7#vLp2Rt9,""带引号的昵称"",101`r`n`r`n" + 'q' + $sfx + ',Qm7#vLp2Rt9,空行之后'
$q = Invoke-Api -Method POST -Path '/api/v1/users/import' -Session $adminS -RawBody $quoteCsv -ContentType 'text/csv; charset=utf-8'
Check '带引号与空行的 CSV 不导致 500' ((Get-Code $q) -eq 200) ("code=" + (Get-Code $q) + " msg=" + (Get-Msg $q))

# ---------- 九、状态机与删除后再操作 ----------
Write-Log ''
Write-Log '【九】状态机与"删除之后再操作"'
$rid = $null
$rolesRows = Get-Rows (Invoke-Api -Path '/api/v1/roles?page=1&size=100' -Session $adminS)
foreach ($x in $rolesRows) { if ($x.roleCode -eq $roleCodeEdge) { $rid = $x.id } }
if ($rid) {
    Check '删除角色' ((Get-Code (Invoke-Api -Method DELETE -Path ('/api/v1/roles/' + $rid) -Session $adminS)) -eq 200) ''
    $again = Invoke-Api -Method DELETE -Path ('/api/v1/roles/' + $rid) -Session $adminS
    Check '重复删除同一角色返回明确业务码（非 500）' ((Get-Code $again) -ne 200 -and (Get-Code $again) -ne $null) ("code=" + (Get-Code $again) + " msg=" + (Get-Msg $again))
    $updAfterDel = Invoke-Api -Method PUT -Path ('/api/v1/roles/' + $rid) -Session $adminS -Body @{ roleCode = $roleCodeEdge; roleName = '删除后再改'; dataScope = 5; sort = 99; status = 1 }
    Check '已删除的角色不能再修改（13005/10003）' (@(13005, 10003, 400) -contains (Get-Code $updAfterDel)) ("code=" + (Get-Code $updAfterDel))
}

# ---------- 十、并发登录与重复登录 ----------
Write-Log ''
Write-Log '【十】同一账号的多个会话'
$s1 = Login 'editor' '123456'
$s2 = Login 'editor' '123456'
Check '同一账号可以有两个会话（当前设计允许）' ((Get-Code $s1.Result) -eq 200 -and (Get-Code $s2.Result) -eq 200) ''
$c1 = Invoke-Api -Path '/api/v1/auth/current' -Session $s1.Session
$c2 = Invoke-Api -Path '/api/v1/auth/current' -Session $s2.Session
Check '两个会话都能拿到用户态' ((Get-Code $c1) -eq 200 -and (Get-Code $c2) -eq 200) ''
$logout = Invoke-Api -Method POST -Path '/api/v1/auth/logout' -Session $s1.Session
Check '退出登录成功' ((Get-Code $logout) -eq 200) ("code=" + (Get-Code $logout))
$afterLogout = Invoke-Api -Path '/api/v1/auth/current' -Session $s1.Session
Check '退出后该会话失效（401）' ($afterLogout.Status -eq 401 -or (Get-Code $afterLogout) -eq 401) ("http=" + $afterLogout.Status)
$otherStill = Invoke-Api -Path '/api/v1/auth/current' -Session $s2.Session
Check '另一个会话不受影响（200）' ((Get-Code $otherStill) -eq 200) ("code=" + (Get-Code $otherStill))

# ---------- 十一、超长与特殊字符 ----------
Write-Log ''
Write-Log '【十一】特殊字符与超长输入'
$emojiUser = 'em' + $sfx.ToLower()
$em = Invoke-Api -Method POST -Path '/api/v1/users' -Session $adminS -Body @{ username = $emojiUser; password = 'Qm7#vLp2Rt9'; nickname = '🙂表情昵称😀'; status = 1; deptId = 101 }
Check '昵称含 emoji 能正常创建' ((Get-Code $em) -eq 200) ("code=" + (Get-Code $em) + " msg=" + (Get-Msg $em))
$emojiSearch = Invoke-Api -Path ('/api/v1/users?page=1&size=5&nickname=' + [uri]::EscapeDataString('🙂')) -Session $adminS
Check '按 emoji 搜索不报错' ((Get-Code $emojiSearch) -eq 200) ("code=" + (Get-Code $emojiSearch) + " 命中=" + (Get-Data $emojiSearch).total)
$nulish = Invoke-Api -Method POST -Path '/api/v1/users' -Session $adminS -Body @{ username = ('nu' + $sfx.ToLower()); password = 'Qm7#vLp2Rt9'; nickname = "含`t制表符 与换行`n"; status = 1; deptId = 101 }
Check '昵称含制表符/换行不导致 500' ((Get-Code $nulish) -eq 200 -or (Get-Code $nulish) -eq 400) ("code=" + (Get-Code $nulish))
$emptyNick = Invoke-Api -Method POST -Path '/api/v1/users' -Session $adminS -Body @{ username = ('nem' + $sfx.ToLower()); password = 'Qm7#vLp2Rt9'; nickname = ''; status = 1; deptId = 101 }
Check '空昵称被校验拦（400）' ((Get-Code $emptyNick) -eq 400) ("code=" + (Get-Code $emptyNick))
$dashUser = Invoke-Api -Method POST -Path '/api/v1/users' -Session $adminS -Body @{ username = ('u-' + $sfx.ToLower()); password = 'Qm7#vLp2Rt9'; nickname = '带横线用户名'; status = 1; deptId = 101 }
Write-Log ('    用户名带横线：code=' + (Get-Code $dashUser) + ' ' + (Get-Msg $dashUser))

# ---------- 十二、日志与报表在数据变多后 ----------
Write-Log ''
Write-Log '【十二】数据量变大后的分页与统计'
$p10 = Invoke-Api -Path '/api/v1/users?page=10&size=10' -Session $adminS
Check '第 10 页（超出数据量）返回空列表而不是报错' ((Get-Code $p10) -eq 200) ("code=" + (Get-Code $p10) + " 命中=" + (Get-Rows $p10).Count)
$stats = Get-Data (Invoke-Api -Path '/api/v1/logs/stats' -Session $adminS)
Check '日志统计接口在大数据量下仍可用' ($null -ne $stats) ''
$ov = Get-Data (Invoke-Api -Path '/api/v1/reports/overview' -Session $adminS)
Check '报表概览在大数据量下仍可用' ($null -ne $ov) ''

Write-Log ''
Write-Log '=========================================================='
Write-Log (' 第 ' + $Round + ' 轮结果：PASS ' + $script:pass + ' / FAIL ' + $script:fail + ' / 共 ' + ($script:pass + $script:fail) + ' 项')
Write-Log '=========================================================='

$outPath = if ([System.IO.Path]::IsPathRooted($OutputFile)) { $OutputFile } else { Join-Path (Get-Location) $OutputFile }
$mode = if ($Round -eq 1) { 'w' } else { 'a' }
$writer = New-Object System.IO.StreamWriter($outPath, ($Round -ne 1), (New-Object System.Text.UTF8Encoding $false))
$writer.WriteLine(($script:lines -join "`r`n"))
$writer.WriteLine('')
$writer.Close()
Write-Log (' 明细写入 ' + $outPath)
if ($script:fail -gt 0) { exit 1 } else { exit 0 }
