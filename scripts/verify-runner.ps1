# SkillProof Runner 端到端验收
# 需要：本地 MySQL 可用、Node/npm 可执行、Edge/Chrome 可执行。
# 用法：powershell -ExecutionPolicy Bypass -File scripts/verify-runner.ps1

$ErrorActionPreference = "Stop"
$Root = Split-Path -Parent $PSScriptRoot
$Backend = Join-Path $Root "backend"
$Port = 8084
$Base = "http://127.0.0.1:$Port/api"
$Jar = Join-Path $Backend "target\skillproof-backend.jar"
if ($null -eq (Get-Command node -ErrorAction SilentlyContinue) -or
        $null -eq (Get-Command npm -ErrorAction SilentlyContinue)) {
    Write-Host "SKIPPED: 未找到 node/npm，无法执行真实 Runner 端到端验收"
    exit 0
}

function HttpJson([string]$Method, [string]$Url, $Headers = $null, $Body = $null) {
    # Windows PowerShell 5.1 默认按非 UTF-8 解析 JSON；这里统一按 UTF-8 解码，避免中文乱码。
    $params = @{
        Uri = $Url
        Method = $Method
        UseBasicParsing = $true
        TimeoutSec = 30
    }
    if ($null -ne $Headers) { $params.Headers = $Headers }
    if ($null -ne $Body) {
        $json = $Body | ConvertTo-Json -Depth 8
        $params.ContentType = "application/json; charset=utf-8"
        $params.Body = [Text.Encoding]::UTF8.GetBytes($json)
    }
    $resp = Invoke-WebRequest @params
    $stream = $resp.RawContentStream
    if ($null -eq $stream) { return $null }
    $text = [Text.Encoding]::UTF8.GetString($stream.ToArray())
    if ([string]::IsNullOrWhiteSpace($text)) { return $null }
    return $text | ConvertFrom-Json
}

function Wait-Health([int]$TimeoutSec) {
    $deadline = (Get-Date).AddSeconds($TimeoutSec)
    while ((Get-Date) -lt $deadline) {
        try {
            $h = HttpJson "GET" "$Base/health"
            if ($h.status -eq "ok") { return $h }
        } catch {
            Start-Sleep -Seconds 1
        }
    }
    throw "后端未在 $TimeoutSec 秒内就绪（$Base/health）"
}

function Login([string]$Username, [string]$Password) {
    $resp = HttpJson "POST" "$Base/auth/login" $null @{ username = $Username; password = $Password }
    return $resp.token
}

function Api([string]$Method, [string]$Path, [string]$Token, $Body = $null) {
    return HttpJson $Method "$Base$Path" @{ Authorization = "Bearer $Token" } $Body
}

function Wait-Submission([string]$Token, [long]$SubmissionId, [int]$TimeoutSec) {
    $deadline = (Get-Date).AddSeconds($TimeoutSec)
    while ((Get-Date) -lt $deadline) {
        $d = Api "GET" "/submissions/$SubmissionId" $Token
        if ($d.status -in @("SCORED", "REVIEWED", "FAILED")) { return $d }
        Start-Sleep -Seconds 2
    }
    throw "提交 $SubmissionId 未在 $TimeoutSec 秒内完成评测"
}

function Test-PortFree([int]$Port) {
    # 仅探测端口是否空闲，不终止任何进程。
    $listeners = @(Get-NetTCPConnection -LocalPort $Port -State Listen -ErrorAction SilentlyContinue)
    return ($listeners.Count -eq 0)
}

function Get-ListeningPid([int]$Port) {
    $listener = Get-NetTCPConnection -LocalPort $Port -State Listen -ErrorAction SilentlyContinue |
        Select-Object -First 1
    if ($null -eq $listener) { return $null }
    return [int]$listener.OwningProcess
}

function Stop-ProcessTree([int]$ProcessId) {
    # 只终止给定 PID 及其后代，绝不按进程名批量清理。
    if ($null -eq $ProcessId -or $ProcessId -le 0) { return }
    if ($null -eq (Get-Process -Id $ProcessId -ErrorAction SilentlyContinue)) { return }
    & taskkill /PID $ProcessId /T /F 2>&1 | Out-Null
    Start-Sleep -Milliseconds 500
    if ($null -eq (Get-Process -Id $ProcessId -ErrorAction SilentlyContinue)) { return }
    # taskkill 失败或父进程已退出时，回退为 Win32_Process 子孙收集并自底向上终止。
    $all = @(Get-CimInstance Win32_Process -ErrorAction SilentlyContinue)
    $descendants = New-Object System.Collections.ArrayList
    $queue = New-Object System.Collections.Queue
    $queue.Enqueue([int]$ProcessId)
    while ($queue.Count -gt 0) {
        $current = [int]$queue.Dequeue()
        foreach ($proc in $all) {
            if ([int]$proc.ParentProcessId -eq $current -and -not $descendants.Contains([int]$proc.ProcessId)) {
                [void]$descendants.Add([int]$proc.ProcessId)
                $queue.Enqueue([int]$proc.ProcessId)
            }
        }
    }
    for ($i = $descendants.Count - 1; $i -ge 0; $i--) {
        Stop-Process -Id $descendants[$i] -Force -ErrorAction SilentlyContinue
    }
    Stop-Process -Id $ProcessId -Force -ErrorAction SilentlyContinue
}

function Wait-PortReleased([int]$Port, [int]$TimeoutSec) {
    # 有界等待，禁止无限轮询。
    $deadline = (Get-Date).AddSeconds($TimeoutSec)
    while ((Get-Date) -lt $deadline) {
        if (Test-PortFree $Port) { return $true }
        Start-Sleep -Milliseconds 500
    }
    return (Test-PortFree $Port)
}

if (-not (Test-Path $Jar)) {
    throw "缺少 $Jar，请先执行：cd backend; mvn -o -q -DskipTests package"
}

# 防止测到旧代码：jar 必须晚于 backend/src/main 与 pom.xml 的最新修改时间，否则直接拒绝执行。
$jarInfo = Get-Item $Jar
$newestSource = Get-ChildItem (Join-Path $Backend "src\main") -Recurse -File -ErrorAction SilentlyContinue |
    Sort-Object LastWriteTime -Descending | Select-Object -First 1
$pomInfo = Get-Item (Join-Path $Backend "pom.xml")
$newestTime = $pomInfo.LastWriteTime
if ($null -ne $newestSource -and $newestSource.LastWriteTime -gt $newestTime) {
    $newestTime = $newestSource.LastWriteTime
}
if ($jarInfo.LastWriteTime -lt $newestTime) {
    throw ("target/skillproof-backend.jar 早于源码（jar={0:yyyy-MM-dd HH:mm:ss}, 源码={1:yyyy-MM-dd HH:mm:ss}），请先重新打包：cd backend; mvn -o -q -DskipTests package" -f $jarInfo.LastWriteTime, $newestTime)
}
Write-Host "JAR 时效校验通过：jar=$($jarInfo.LastWriteTime) >= 源码=$newestTime"

$oldMode = $env:ENGINE_MODE
$oldPort = $env:SERVER_PORT
$oldAppEnv = $env:APP_ENV
$taskId = $null
$subId1 = $null
$subId2 = $null
$badId = $null
$proc = $null
$parentPid = $null
$javaPid = $null
$exitCode = 0
$outLog = Join-Path $Backend "runner-verify.out.log"
$errLog = Join-Path $Backend "runner-verify.err.log"
Remove-Item $outLog, $errLog -ErrorAction SilentlyContinue

# 启动前确认 8084 空闲：若被占用则直接失败，不启动后端、不终止既有占用进程（避免误杀其他服务）。
if (-not (Test-PortFree $Port)) {
    $occupant = Get-ListeningPid $Port
    Write-Host "错误：端口 $Port 已被 PID=$occupant 占用，请先释放后再运行验收；脚本不会终止该进程。"
    exit 1
}
Write-Host "端口检查通过：$Port 空闲"

try {
    # 本地验收显式使用 dev（默认 APP_ENV=prod 会触发生产校验），并强制 runner 模式；finally 中恢复。
    $env:APP_ENV = "dev"
    $env:ENGINE_MODE = "runner"
    $env:SERVER_PORT = "$Port"
    $proc = Start-Process -FilePath "java" -ArgumentList @("-jar", $Jar) `
        -WorkingDirectory $Backend -PassThru `
        -RedirectStandardOutput $outLog -RedirectStandardError $errLog
    $parentPid = [int]$proc.Id
    Write-Host "后端启动：parentPid=$parentPid"
    Start-Sleep -Seconds 2
    if ($proc.HasExited) {
        throw "后端启动失败，退出码 $($proc.ExitCode)，详见 $errLog / $outLog"
    }

    $health = Wait-Health 90
    if ($health.engineMode -ne "runner") { throw "health.engineMode=$($health.engineMode)，预期 runner" }
    if ($health.runnerEnabled -ne $true) { throw "health.runnerEnabled=$($health.runnerEnabled)，预期 true" }
    if (-not (@($health.capabilities) -contains "README 检查")) {
        throw "health.capabilities 未包含 README 检查：$($health.capabilities -join ',')"
    }
    Write-Host "HEALTH OK: engineMode=$($health.engineMode) runnerEnabled=$($health.runnerEnabled) capabilities=$(@($health.capabilities) -join ',')"

    $teacher = Login "zhoumin" "Teacher@123"
    $student1 = Login "20230101" "Student@123"
    $student2 = Login "20230102" "Student@123"
    $student3 = Login "20230103" "Student@123"

    function Assert-RunnerSuccess([long]$SubmissionId, [string]$Label) {
        $detail = Wait-Submission $teacher $SubmissionId 300
        if ($detail.status -ne "SCORED") {
            throw "$Label status=$($detail.status)，预期 SCORED；summary=$($detail.summaryText)"
        }
        $readme = @($detail.scoreItems | Where-Object { $_.itemCode -eq "readme" }) | Select-Object -First 1
        if ($null -eq $readme) { throw "$Label 未找到 readme 评分项" }
        if ($readme.evaluationStatus -ne "AUTO_EVALUATED") {
            throw "$Label readme evaluationStatus=$($readme.evaluationStatus)，预期 AUTO_EVALUATED"
        }
        if ([double]$readme.score -ne [double]$readme.maxScore) {
            throw "$Label readme score=$($readme.score)/$($readme.maxScore)，预期满分"
        }
        if ([int]$detail.autoScoredCount -lt 1) { throw "$Label autoScoredCount=$($detail.autoScoredCount)，预期 >=1" }
        if ($detail.scoreAvailable -ne $true) { throw "$Label scoreAvailable=$($detail.scoreAvailable)，预期 true" }
        $unexpected = @($detail.scoreItems | Where-Object {
            $_.itemCode -ne "readme" -and $_.evaluationStatus -eq "AUTO_EVALUATED"
        })
        if ($unexpected.Count -gt 0) {
            throw "$Label 出现未实现指标的自动分：$($unexpected.itemCode -join ',')"
        }

        $artsRaw = Api "GET" "/submissions/$SubmissionId/artifacts" $teacher
        $arts = @()
        foreach ($a in @($artsRaw)) {
            if ($a -is [System.Array]) { $arts += $a } else { $arts += $a }
        }
        $names = @($arts | ForEach-Object { $_.fileName })
        Write-Host "$Label ARTIFACTS: count=$($arts.Count) names=$($names -join ',')"
        foreach ($required in @("screenshot-1440.png", "screenshot-768.png", "screenshot-375.png", "build.log", "console.log", "test-report.txt")) {
            if (-not ($names -contains $required)) { throw "$Label 缺少证据文件：$required" }
        }
        if ($arts.Count -lt 6) { throw "$Label 证据文件数量=$($arts.Count)，预期 >=6" }
        Write-Host "$Label OK: submissionId=$SubmissionId readme=$($readme.score)/$($readme.maxScore) autoScoredCount=$($detail.autoScoredCount) artifacts=$($arts.Count)"
        return $detail
    }

    $code = "QA-RUNNER-" + [DateTimeOffset]::UtcNow.ToUnixTimeSeconds()
    $task = Api "POST" "/tasks" $teacher @{
        code = $code
        title = "Runner README 端到端验收"
        description = "scripts/verify-runner.ps1 自动创建"
        track = "web"
        difficulty = "简单"
        maxScore = 100
        rubricTemplate = "WEB-101"
        targetClasses = ""
        publishNow = $true
    }
    $taskId = [long]$task.id

    # 两个不同学生同时提交，验证并发 Runner 使用系统分配端口、互不冲突。
    $sub1 = Api "POST" "/tasks/$taskId/submissions" $student1 @{ repoUrl = "fixture://web-101" }
    $sub2 = Api "POST" "/tasks/$taskId/submissions" $student2 @{ repoUrl = "fixture://web-101" }
    $subId1 = [long]$sub1.id
    $subId2 = [long]$sub2.id
    Write-Host "CONCURRENT submissions: $subId1, $subId2"
    $detail1 = Assert-RunnerSuccess $subId1 "SUCCESS-1"
    $detail2 = Assert-RunnerSuccess $subId2 "SUCCESS-2"
    Write-Host "SUCCESS PATH OK: taskId=$taskId submissionIds=$subId1,$subId2"

    $bad = Api "POST" "/tasks/$taskId/submissions" $student3 @{ repoUrl = "fixture://does-not-exist" }
    $badId = [long]$bad.id
    $badDetail = Wait-Submission $teacher $badId 120
    if ($badDetail.status -ne "FAILED") {
        throw "失败路径 status=$($badDetail.status)，预期 FAILED"
    }
    if ($badDetail.summaryText -notmatch "示例项目不存在") {
        throw "失败路径摘要未包含 fixture 不存在原因：$($badDetail.summaryText)"
    }
    Write-Host "FAILURE PATH OK: submissionId=$badId status=$($badDetail.status) summary=$($badDetail.summaryText)"
    Write-Host "RUNNER VERIFY PASSED"
}
finally {
    # 无论 $proc.HasExited 真假，都清理本次启动的整个进程树：父进程可能已退出而 Java 子进程仍监听 8084。
    if ($null -eq $javaPid) {
        $portPid = Get-ListeningPid $Port
        if ($null -ne $portPid -and $portPid -gt 0) {
            $portProcInfo = Get-CimInstance Win32_Process -Filter "ProcessId=$portPid" -ErrorAction SilentlyContinue
            if ($null -ne $portProcInfo -and $portProcInfo.CommandLine -like "*skillproof-backend.jar*") {
                $javaPid = $portPid
            }
        }
    }
    $cleanupPids = @()
    if ($null -ne $parentPid -and $parentPid -gt 0) { $cleanupPids += $parentPid }
    if ($null -ne $javaPid -and $javaPid -gt 0 -and ($cleanupPids -notcontains $javaPid)) { $cleanupPids += $javaPid }
    foreach ($cleanupPid in $cleanupPids) {
        Stop-ProcessTree $cleanupPid
    }
    $released = Wait-PortReleased $Port 10
    $finalJavaPid = Get-ListeningPid $Port
    if (-not $released) {
        Write-Host "错误：清理后端口 $Port 仍被 PID=$finalJavaPid 占用，未释放。"
        Write-Host "parentPid=$parentPid javaPid=$finalJavaPid portReleased=false"
        $exitCode = 1
    } else {
        Write-Host "parentPid=$parentPid javaPid=$javaPid portReleased=true"
        Write-Host "Runner 验证实例已停止"
    }
    # 清理本次创建的本地证据目录（数据库中的 QA 记录无删除 API，需人工清理）
    foreach ($cleanupId in @($subId1, $subId2, $badId)) {
        if ($null -ne $cleanupId -and $cleanupId -gt 0) {
            $dir = Join-Path $Backend "data\evidence\$cleanupId"
            if (Test-Path $dir) {
                Remove-Item $dir -Recurse -Force -ErrorAction SilentlyContinue
            }
        }
    }
    Remove-Item $outLog, $errLog -ErrorAction SilentlyContinue
    if ($null -eq $oldMode) { Remove-Item Env:ENGINE_MODE -ErrorAction SilentlyContinue } else { $env:ENGINE_MODE = $oldMode }
    if ($null -eq $oldPort) { Remove-Item Env:SERVER_PORT -ErrorAction SilentlyContinue } else { $env:SERVER_PORT = $oldPort }
    if ($null -eq $oldAppEnv) { Remove-Item Env:APP_ENV -ErrorAction SilentlyContinue } else { $env:APP_ENV = $oldAppEnv }

    # 数据库中的 QA 记录无删除 API，脚本不自动删库：明确输出本次创建的标识，供人工清理。
    $qaSubs = @($subId1, $subId2, $badId) | Where-Object { $null -ne $_ -and $_ -gt 0 }
    $qaTask = if ($null -ne $taskId -and $taskId -gt 0) { $taskId } else { '(未创建)' }
    Write-Host "QA 清理提示：taskId=$qaTask; submissionIds=$($qaSubs -join ',')；本地 MySQL 中的 QA 任务/提交记录需人工删除（脚本不自动清理数据库）。"
    if ($exitCode -ne 0) { exit $exitCode }
}