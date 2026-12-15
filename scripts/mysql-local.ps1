# mysql-local.ps1 — 本地 MySQL 容器状态判定、端口选择与重建修复。
# 依赖 dev-common.ps1 中的通用函数。

function Get-MySqlConfiguredHostPort {
    $result = Invoke-External 'docker' @('inspect', '--format', '{{range $p, $conf := .HostConfig.PortBindings}}{{(index $conf 0).HostIp}}:{{(index $conf 0).HostPort}}{{end}}', $script:MySqlContainerName)
    if ($result.ExitCode -ne 0) { return $null }
    $text = (($result.Output -join '') -as [string]).Trim()
    if ($text -match ':(\d+)$') { return [int]$Matches[1] }
    return $null
}

# 在容器内用应用账号连一次数据库；只有服务端就绪且账号可用才返回 true。
function Test-MySqlAppLogin([string]$ContainerName = $script:MySqlContainerName) {
    if (-not (Test-ContainerExists $ContainerName)) { return $false }
    $previousPreference = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try {
        $command = 'exec mysql --protocol=TCP -h127.0.0.1 -u"$MYSQL_USER" -p"$MYSQL_PASSWORD" -N smart_web_test'
        $output = @('SELECT 1;' | & docker exec -i $ContainerName sh -c $command 2>$null)
        $exitCode = $LASTEXITCODE
        if ($null -eq $exitCode) { return $false }
        return ($exitCode -eq 0 -and (($output -join "`n").Trim() -eq '1'))
    } catch {
        return $false
    } finally {
        $ErrorActionPreference = $previousPreference
    }
}

function Get-MySqlStatus {
    $state = Get-ContainerState $script:MySqlContainerName
    $published = Get-ContainerPublishedPort $script:MySqlContainerName '3306/tcp'
    $configured = Get-MySqlConfiguredHostPort
    $reachable = $false
    $loginOk = $false
    if ($state -eq 'running' -and $published) {
        $reachable = Test-LocalTcpPort $published
        if ($reachable) { $loginOk = Test-MySqlAppLogin }
    }
    return [pscustomobject]@{
        ContainerExists = [bool]$state
        State           = $state
        PublishedPort   = $published
        ConfiguredPort  = $configured
        HostReachable   = [bool]$reachable
        AppLoginOk      = [bool]$loginOk
        VolumeExists    = (Test-DockerVolume $script:MySqlVolumeName)
        RecordedPort    = (Read-RuntimePort 'mysql')
        SecretExists    = (Test-Path -LiteralPath $script:SecretPath)
    }
}

function Get-MySqlContainerLogTail([int]$Lines = 20) {
    $result = Invoke-External 'docker' @('logs', '--tail', [string]$Lines, $script:MySqlContainerName)
    $text = @($result.Output | ForEach-Object { "$_" } | Where-Object { $_ -and $_ -notmatch '^docker :' -and $_ -notmatch '^\s*\+' -and $_ -notmatch 'CategoryInfo|FullyQualifiedErrorId|所在位置' })
    return ($text -join [Environment]::NewLine)
}

function Select-MySqlHostPort([int]$Preferred = 0, [int]$ExcludePort = 0) {
    $candidates = @()
    if ($Preferred -gt 0) { $candidates += $Preferred }
    $recorded = Read-RuntimePort 'mysql'
    if ($recorded -gt 0) { $candidates += $recorded }
    # 3307 与旧版保持一致；其余为 Windows 保留区间之外的常用候选端口。
    $candidates += 3307, 23306, 13306, 33306, 43306, 13307, 23307, 33307, 13308, 23308, 13309, 23309

    foreach ($candidate in ($candidates | Select-Object -Unique)) {
        if ($ExcludePort -gt 0 -and $candidate -eq $ExcludePort) { continue }
        if (Test-LocalPortBindable $candidate -and -not (Test-DockerHostPortBusy $candidate $script:MySqlContainerName)) {
            return [int]$candidate
        }
    }

    $dynamicPort = Get-FreeTcpPort
    if ($dynamicPort -gt 0) { return $dynamicPort }
    throw '找不到可用于 MySQL 的主机端口：3307 及候选端口都不可用。请运行 scripts/start-all.ps1 -Action Diagnose 查看端口占用。'
}

function New-MySqlContainer([int]$Port) {
    if (-not (Test-Path -LiteralPath $script:SecretPath)) {
        throw '缺少 .env.local，无法创建 MySQL 容器；请先运行 scripts/setup-dev-mysql.ps1。'
    }
    if (Test-ContainerExists $script:MySqlContainerName) {
        $remove = Invoke-External 'docker' @('rm', '-f', $script:MySqlContainerName)
        if ($remove.ExitCode -ne 0) {
            throw "删除旧 MySQL 容器失败：$((@($remove.Output) -join ' '))"
        }
    }
    $publish = "127.0.0.1:${Port}:3306"
    $mount = "$($script:MySqlVolumeName):/var/lib/mysql"
    $run = Invoke-External 'docker' @('run', '-d', '--name', $script:MySqlContainerName, '--env-file', $script:SecretPath, '-p', $publish, '-v', $mount, 'mysql:8.0')
    if ($run.ExitCode -ne 0) {
        throw "MySQL 容器创建失败（端口 $Port）：$((@($run.Output) -join ' '))"
    }
}

function Wait-MySqlReady([int]$Port, [int]$TimeoutSeconds = 120) {
    $deadline = (Get-Date).AddSeconds($TimeoutSeconds)
    while ((Get-Date) -lt $deadline) {
        $state = Get-ContainerState $script:MySqlContainerName
        if ($state -eq 'exited' -or $state -eq 'dead') {
            throw "MySQL 容器已退出（状态：$state）。容器日志：`n$(Get-MySqlContainerLogTail 20)"
        }
        if ($state -eq 'running' -and (Test-LocalTcpPort $Port) -and (Test-MySqlAppLogin)) {
            return $true
        }
        Start-Sleep -Seconds 2
    }
    $portState = if (Test-LocalTcpPort $Port) { '可连接' } else { '无法连接' }
    throw "MySQL 在 $TimeoutSeconds 秒内未就绪：127.0.0.1:$Port $portState，或应用账号无法登录。`n容器日志：`n$(Get-MySqlContainerLogTail 20)"
}

# 确保本地 MySQL 可用：能用就复用，状态/端口映射不对就重建容器（保留数据卷）。
function Ensure-MySqlContainer {
    param(
        [int]$Port = 0,
        [switch]$ResetVolume,
        [switch]$Quiet
    )

    if (-not (Test-DockerReady)) {
        throw 'Docker 引擎未就绪：请先启动 Docker Desktop。'
    }

    $status = Get-MySqlStatus
    if (-not $status.SecretExists -and ($status.ContainerExists -or $status.VolumeExists)) {
        throw '数据库容器或数据卷已存在，但 .env.local 丢失；请恢复原凭据文件（不要重新生成，否则账号与已有数据不一致）。'
    }

    $targetPort = 0
    $notes = @()

    if ($ResetVolume) {
        if ($status.ContainerExists) {
            $remove = Invoke-External 'docker' @('rm', '-f', $script:MySqlContainerName)
            if ($remove.ExitCode -ne 0) { throw "删除 MySQL 容器失败：$((@($remove.Output) -join ' '))" }
        }
        if ($status.VolumeExists) {
            $removeVolume = Invoke-External 'docker' @('volume', 'rm', $script:MySqlVolumeName)
            if ($removeVolume.ExitCode -ne 0) { throw "删除 MySQL 数据卷失败：$((@($removeVolume.Output) -join ' '))" }
        }
        $targetPort = Select-MySqlHostPort $Port
        New-MySqlContainer $targetPort
        Wait-MySqlReady $targetPort 180 | Out-Null
        Write-RuntimePort 'mysql' $targetPort
        if (-not $Quiet) { Write-Ok "已重建 MySQL 容器与数据卷：127.0.0.1:$targetPort" }
        return [pscustomobject]@{ Port = $targetPort; Reused = $false; Recreated = $true; Notes = @('已按请求重建数据卷') }
    }

    # 1) 容器运行中且端口映射存在：先尝试按现有映射复用。
    if ($status.ContainerExists -and $status.State -eq 'running' -and $status.PublishedPort -and
        ($Port -eq 0 -or $Port -eq $status.PublishedPort)) {
        try {
            Wait-MySqlReady $status.PublishedPort 20 | Out-Null
            Write-RuntimePort 'mysql' $status.PublishedPort
            if (-not $Quiet) { Write-Ok "MySQL 已在运行并复用：127.0.0.1:$($status.PublishedPort)" }
            return [pscustomobject]@{ Port = $status.PublishedPort; Reused = $true; Recreated = $false; Notes = @() }
        } catch {
            $notes += "现有端口 127.0.0.1:$($status.PublishedPort) 未通过健康检查：$($_.Exception.Message)"
        }
    }

    # 2) 容器已停止：直接拉起现有容器（端口映射不可用时再重建）。
    if ($status.ContainerExists -and $status.State -ne 'running' -and
        ($Port -eq 0 -or $Port -eq $status.PublishedPort -or $Port -eq $status.ConfiguredPort)) {
        $start = Invoke-External 'docker' @('start', $script:MySqlContainerName)
        if ($start.ExitCode -eq 0) {
            $startPort = if ($status.PublishedPort) { $status.PublishedPort } elseif ($status.ConfiguredPort) { $status.ConfiguredPort } else { 0 }
            if ($startPort -gt 0) {
                try {
                    Wait-MySqlReady $startPort 60 | Out-Null
                    Write-RuntimePort 'mysql' $startPort
                    if (-not $Quiet) { Write-Ok "MySQL 容器已启动并复用：127.0.0.1:$startPort" }
                    return [pscustomobject]@{ Port = $startPort; Reused = $true; Recreated = $false; Notes = @() }
                } catch {
                    if ((Test-LocalTcpPort $startPort) -and -not (Test-MySqlAppLogin)) {
                        throw ("MySQL 端口 127.0.0.1:$startPort 可访问，但 .env.local 中的账号无法登录。" +
                            "数据卷中的账号与凭据文件不一致；请恢复原来的 .env.local，或用 scripts/setup-dev-mysql.ps1 -Action Repair -ResetVolume 重建本地数据库（会删除现有数据）。")
                    }
                    $notes += "启动现有容器后端口 $startPort 仍不可用，改为重建容器"
                }
            } else {
                $notes += '现有容器没有可用端口配置，改为重建容器'
            }
        } else {
            $notes += "启动现有容器失败：$((@($start.Output) -join ' '))"
        }
    }

    # 3) 端口可访问但账号无法登录：数据卷与 .env.local 不一致，重建容器无法解决。
    if ($status.ContainerExists -and $status.State -eq 'running' -and $status.PublishedPort -and
        $status.HostReachable -and -not $status.AppLoginOk) {
        throw ("MySQL 端口 127.0.0.1:$($status.PublishedPort) 可访问，但 .env.local 中的账号无法登录。" +
            "数据卷中的账号与凭据文件不一致；请恢复原来的 .env.local，或用 scripts/setup-dev-mysql.ps1 -Action Repair -ResetVolume 重建本地数据库（会删除现有数据）。")
    }

    if ($status.ContainerExists -and $status.PublishedPort -and $Port -gt 0 -and $Port -ne $status.PublishedPort) {
        $notes += "按指定端口 $Port 重建容器"
    }
    elseif ($status.ContainerExists -and $status.State -eq 'running' -and -not $status.PublishedPort) {
        $configured = if ($status.ConfiguredPort) { $status.ConfiguredPort } else { '未知' }
        $reason = Get-PortConflictReason ([int]$status.ConfiguredPort)
        $detail = if ($reason) { $reason } else { 'Docker 未实际发布端口（Docker Desktop 端口转发失败）' }
        $notes += "容器在运行，但 3306 没有映射到本机端口：配置端口 $configured，$detail"
    }
    elseif ($status.ContainerExists -and $status.State -ne 'running') {
        $notes += "容器未运行（状态：$($status.State)）"
    }
    elseif ($status.ContainerExists -and $status.State -eq 'running' -and $status.PublishedPort -and -not $status.HostReachable) {
        $notes += "127.0.0.1:$($status.PublishedPort) 无法连接"
    }
    elseif (-not $status.ContainerExists) {
        $notes += '尚未创建 MySQL 容器'
    }

    # 3) 修复：重建容器（数据卷保留），自动选择可绑定的宿主机端口。
    $targetPort = Select-MySqlHostPort $Port
    New-MySqlContainer $targetPort
    Wait-MySqlReady $targetPort 180 | Out-Null
    Write-RuntimePort 'mysql' $targetPort
    if (-not $Quiet) {
        foreach ($note in $notes) { Write-Warn $note }
        Write-Ok "MySQL 已就绪：127.0.0.1:$targetPort（容器 $($script:MySqlContainerName)）"
    }
    return [pscustomobject]@{ Port = $targetPort; Reused = $false; Recreated = $true; Notes = $notes }
}

function Stop-MySqlContainer {
    $state = Get-ContainerState $script:MySqlContainerName
    if (-not $state) {
        Write-Info 'MySQL 容器不存在，无需停止。'
        return
    }
    if ($state -ne 'running') {
        Write-Info "MySQL 容器未运行（状态：$state）。"
        return
    }
    $result = Invoke-External 'docker' @('stop', $script:MySqlContainerName)
    if ($result.ExitCode -ne 0) {
        throw "停止 MySQL 容器失败：$((@($result.Output) -join ' '))"
    }
    Write-Ok '已停止 MySQL 容器（数据卷保留）。'
}

function Show-MySqlStatus {
    $status = Get-MySqlStatus
    $stateText = if ($status.ContainerExists) { $status.State } else { '不存在' }
    $publishedText = if ($status.PublishedPort) { "127.0.0.1:$($status.PublishedPort)" } else { '无（未发布端口）' }
    $configuredText = if ($status.ConfiguredPort) { [string]$status.ConfiguredPort } else { '无' }

    $line = "MySQL 容器：$stateText；实际发布端口：$publishedText；容器配置端口：$configuredText"
    if ($status.State -eq 'running' -and -not $status.PublishedPort) {
        $reason = ''
        if ($status.ConfiguredPort) { $reason = Get-PortConflictReason ([int]$status.ConfiguredPort) }
        $suffix = if ($reason) { "，$reason" } else { '' }
        Write-Warn "$line$suffix"
    } else {
        Write-Step $line
    }

    if ($status.HostReachable) {
        if ($status.AppLoginOk) {
            Write-Ok '数据库端口可连接，应用账号登录成功'
        } else {
            Write-Fail '数据库端口可连接，但 .env.local 中的应用账号无法登录（数据卷与凭据不一致）'
        }
    } elseif ($status.State -eq 'running') {
        Write-Fail '数据库端口无法从本机连接'
    } else {
        Write-Info '数据库未运行'
    }

    $recorded = $status.RecordedPort
    if ($recorded -gt 0 -and $recorded -ne $status.PublishedPort) {
        Write-Info "运行时记录的端口：$recorded（与当前实际发布端口不一致，启动时会自动更新）"
    }
}
