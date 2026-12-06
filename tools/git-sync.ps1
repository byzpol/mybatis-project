<#
.SYNOPSIS
    成员C 权限域模块仓库 —— 跟主工程仓库（GitHub）保持同步的小工具。

.DESCRIPTION
    这个脚本只做四件事，都是"看一眼 / 改一处"级别的操作，不做自动合并：

      status      看当前分支、与主工程的差距、有哪些提交没同步
      fetch       把主工程的最新提交与标签拉下来（只拉不合并）
      bundle      打一个离线包（.bundle），可以邮件/U 盘交给别人，别人 clone 下来就是完整历史
      set-author  把全部提交的作者名与邮箱改成你自己的（历史提交是占位身份写的）

.EXAMPLE
    powershell -NoProfile -ExecutionPolicy Bypass -File tools\git-sync.ps1 -Action status
    powershell -NoProfile -ExecutionPolicy Bypass -File tools\git-sync.ps1 -Action fetch
    powershell -NoProfile -ExecutionPolicy Bypass -File tools\git-sync.ps1 -Action bundle -BundlePath memberC.bundle
    powershell -NoProfile -ExecutionPolicy Bypass -File tools\git-sync.ps1 -Action set-author -Name "张三" -Email "2024199x@school.edu.cn"

.NOTES
    推送（git push）需要你自己的 GitHub 凭据，脚本不做这一步，避免把口令写进文件。
    推之前先跑 -Action status 看一眼，别把别人的提交盖掉。
#>
param(
    [Parameter(Mandatory = $true)]
    [ValidateSet('status', 'fetch', 'bundle', 'set-author')]
    [string]$Action,

    [string]$BundlePath = 'memberC-module.bundle',
    [string]$Name,
    [string]$Email,
    [string]$RepoRoot
)

chcp 65001 | Out-Null
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8
$ErrorActionPreference = 'Stop'

if (-not $RepoRoot) {
    $RepoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
}

function Invoke-Git {
    param([string[]]$GitArgs, [switch]$AllowFail)
    & git -C $RepoRoot @GitArgs
    if ($LASTEXITCODE -ne 0 -and -not $AllowFail) {
        throw ('git ' + ($GitArgs -join ' ') + ' 失败，退出码 ' + $LASTEXITCODE)
    }
}

Write-Output ('仓库：' + $RepoRoot)

switch ($Action) {

    'status' {
        Write-Output '--- 当前分支 ---'
        Invoke-Git @('branch', '-vv')
        Write-Output ''
        Write-Output '--- 与主工程的差距（本地 main 有、origin/main 没有的提交）---'
        Invoke-Git @('log', '--oneline', 'main', '--not', 'origin/main') -AllowFail
        Write-Output ''
        Write-Output '--- 主工程有、本地还没拉下来的提交 ---'
        Invoke-Git @('log', '--oneline', 'origin/main', '--not', 'main') -AllowFail
        Write-Output ''
        Write-Output '--- 标签（memberC/ 前缀是模块自己的，其余是主工程的）---'
        Invoke-Git @('tag', '-l')
        Write-Output ''
        Write-Output '--- 工作区是否干净（有输出就是有未提交改动）---'
        Invoke-Git @('status', '--porcelain')
        Write-Output '（以上为空即干净）'
    }

    'fetch' {
        $env:GIT_TERMINAL_PROMPT = '0'
        Write-Output '--- 拉取主工程最新提交与标签（只拉，不合并）---'
        Invoke-Git @('fetch', 'origin', '--tags', '--prune')
        Write-Output ''
        Write-Output '--- 拉下来之后的分支位置 ---'
        Invoke-Git @('branch', '-a', '-v')
        Write-Output ''
        Write-Output '下一步通常是：'
        Write-Output '  1) git switch feature/memberC-permission'
        Write-Output '  2) git merge origin/main   （把主工程的新提交合进导入分支，冲突按 docs/Git同步与合并说明.md 处理）'
        Write-Output '  3) 重新 mvn -o test-compile   确认还能编过'
    }

    'bundle' {
        $full = if ([System.IO.Path]::IsPathRooted($BundlePath)) { $BundlePath } else { Join-Path $RepoRoot $BundlePath }
        Write-Output ('--- 打包到 ' + $full + ' ---')
        Invoke-Git @('bundle', 'create', $full, '--all')
        Write-Output ''
        Write-Output ('包大小：' + [Math]::Round((Get-Item $full).Length / 1KB, 1) + ' KB')
        Write-Output ''
        Write-Output '别人拿到这个包之后：'
        Write-Output ('  git clone ' + [System.IO.Path]::GetFileName($full) + ' cms-memberC')
        Write-Output ('  cd cms-memberC && git remote set-url origin https://github.com/byzpol/mybatis-project')
        Write-Output '  git fetch origin --tags     # 之后就能和主工程同步了'
    }

    'set-author' {
        if (-not $Name -or -not $Email) {
            throw 'set-author 需要同时给 -Name 和 -Email'
        }
        Write-Output ('--- 把全部提交的作者改成 ' + $Name + ' <' + $Email + '> ---')
        Write-Output '⚠️ 这会重写全部提交哈希：本地没有推过就没事，推过的话需要 force push。'
        $cmd = 'git commit --amend --no-edit --author="' + $Name + ' <' + $Email + '>"'
        Invoke-Git @('rebase', '--root', '--exec', $cmd, '-q')
        Write-Output ''
        Write-Output '--- 改完的样子 ---'
        Invoke-Git @('log', '--format=%h %ad %an <%ae> %s', '--date=format:%Y-%m-%d %H:%M')
    }
}
