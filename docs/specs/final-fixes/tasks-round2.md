# SkillProof 收尾修复（第二轮）· 编码任务规划（tasks-round2.md）

> 本文件为第三阶段「编码任务规划（第二轮）」产出，输入为第二阶段 `docs/specs/final-fixes/design-round2.md`，并参考 `requirements-round2.md`、基线 `design.md`、基线 `tasks.md` 与**实际读取的源码现状**。
> 定位：本轮为定向修复/扩展（非全新功能），四项问题在存量代码中仍存在可复现缺陷。任务清单按「先源码修复 → 后完整验证」的真实依赖排序；每项含**任务目标 / 涉及文件 / 具体步骤（可勾选）/ 验收标准 / 依赖关系 / 预期验证命令**。
> 本轮范围与硬约束：
> - 不回退第一轮已完成修复与测试；**不删除测试、不降低断言**；不改无关页面与 API，接口字段只增不删、保持兼容。
> - **不伪造** Runner / 日志 / 评分 / 启动成功提示；未执行或环境不具备须如实标注。
> - **明确不做**：华为云 ECS/CCE 部署、Linux/浏览器适配、OBS/Redis/CodeArts 对接、Docker/低权限沙箱、真实 SSIM/Playwright/ESLint/Lighthouse 自动评分；不重写 AI 复盘/Rubric 编辑器/JWT 吊销逻辑。
> - 命名与配置约定：Java 用 camelCase；配置项 kebab-case + 环境变量覆盖（如 `skillproof.env: ${APP_ENV:prod}`）；后端错误消息与 UI 文案用中文。
> - 环境：Node 24.21.0 可用；`mvn` 需离线（`-o`）可运行；本地 MySQL 可用（仅脚本端到端 smoke 与部分启动验证需要）。
> - 基线事实（已实测）：`grep -rc @Test` 合计 **62** 个；`backend/src/test/resources/application.properties` 为 `skillproof.env=dev` + `skillproof.engine.mode=mock`；`RunnerException extends RuntimeException`；`ProductionConfigValidator.validate` 仅被本类 `@PostConstruct check()` 与 `ProductionConfigValidatorTest` 引用。

---

## 一、问题 1（P0）：verify-runner.ps1 真正停止 Java 子进程

> 目标：启动前只探测不杀；退出时以「进程树整体」清理（HasExited 真假均适用）；清理后以「8084 是否释放」为唯一客观成功判据；只终止本次启动进程树；输出区分父 PID / 监听 8084 的 Java PID / 最终端口状态。

### 任务 1：新增端口与进程树辅助函数（脚本本地契约）

- **任务目标**：在 `scripts/verify-runner.ps1` 中新增四个可复用辅助函数，为后续「启动前端口检查」「整树清理」「释放确认」提供基础能力。
- **涉及文件**：`scripts/verify-runner.ps1`
- **具体步骤**：
  - [ ] 新增 `function Test-PortFree([int]$port)`：使用 `Get-NetTCPConnection -LocalPort $port -State Listen -ErrorAction SilentlyContinue`，无监听返回 `$true`，否则 `$false`（仅探测、不终止任何进程）。
  - [ ] 新增 `function Get-ListeningPid([int]$port)`：返回监听该端口的 `OwningProcess`（取第一条；无监听返回 `$null`）。
  - [ ] 新增 `function Stop-ProcessTree([int]$pid)`：优先执行 `taskkill /PID <pid> /T /F`；若失败（如进程已不存在）回退为 `Get-CimInstance Win32_Process` 递归采集该 PID 全部子孙，**自底向上**逐个 `Stop-Process -Force`；**仅作用于给定 PID 及其后代**。
  - [ ] 新增 `function Wait-PortReleased([int]$port, [int]$timeoutSec)`：有界轮询（如每 0.5s 检查一次，不超过 `timeoutSec`），窗口内 `Test-PortFree` 为真返回 `$true`，否则 `$false`（**禁止无限轮询**）。
  - [ ] 四个函数命名与调用风格与脚本既有 `HttpJson`/`Wait-Health` 一致，参数用 `[int]`/`[string]` 显式声明。
- **验收标准**：四个函数均存在且语法正确，`Stop-ProcessTree` 仅作用于入参 PID 树（不会按名字杀 `java`/`node` 全部进程）；`Wait-PortReleased` 具备有界退出条件。
- **依赖关系**：无前置；被任务 2、任务 3 调用。
- **预期验证命令**：`powershell -Command "Get-Content scripts/verify-runner.ps1 | Select-String 'function (Test-PortFree|Get-ListeningPid|Stop-ProcessTree|Wait-PortReleased)'"`（人工比对四个函数存在）。

### 任务 2：启动前 8084 端口占用检查（探测不杀既有进程）

- **任务目标**：在拉起后端前校验 8084 空闲；若被占用则中文报错并以非零退出码结束，且**不得启动后端、不得终止既有占用进程**。
- **涉及文件**：`scripts/verify-runner.ps1`
- **具体步骤**：
  - [ ] 在 jar 时效校验通过、进入 `try` 启动后端**之前**，调用 `Test-PortFree 8084`。
  - [ ] 若返回 `$false`：用 `Get-ListeningPid 8084` 取占用 PID，`Write-Host`/`Write-Error` 输出中文错误（含端口号与占用 PID，如「端口 8084 已被 PID=xxxx 占用，请先释放后再运行验收；脚本不会终止该进程」），随后 `exit 1`（或 `throw`）以非零退出码结束，**不执行 `Start-Process`、不对该 PID 做任何清理**。
  - [ ] 若返回 `$true`：继续原有启动流程。
  - [ ] 确认此检查位于环境变量保存（`$oldMode/$oldPort/$oldAppEnv`）之后、`Start-Process` 之前，确保清理逻辑不误伤既有进程。
- **验收标准**：8084 被占用时脚本以非零退出码结束并打印含端口号的中文占用提示；既有占用进程存活；8084 空闲时正常进入启动流程（可重跑幂等）。
- **依赖关系**：依赖任务 1 的 `Test-PortFree`/`Get-ListeningPid`。
- **预期验证命令**：占用场景实测见任务 15；静态核对 `grep -n "Test-PortFree\|Get-ListeningPid\|exit 1" scripts/verify-runner.ps1`。

### 任务 3：finally 整树清理 + 释放确认 + 区分输出（保留既有断言与环境恢复）

- **任务目标**：重写 `finally` 清理逻辑——无论 `$proc.HasExited` 真假，均整树清理本次进程树；清理后有界等待并确认 8084 释放，仍占用则非零退出且**不打印「已停止」**；输出区分 `parentPid`/`javaPid`/`portReleased`；同时**保留**既有环境变量恢复、证据目录清理、QA 清理提示与全部断言。
- **涉及文件**：`scripts/verify-runner.ps1`
- **具体步骤**：
  - [ ] 启后端后记录 `$parentPid = $proc.Id`；健康检查成功后记录 `$javaPid = Get-ListeningPid 8084`（实际监听 8084 的 Java PID），并在 `HEALTH OK` 输出中或其后打印。
  - [ ] 重写 `finally` 清理段（替换现有 `if ($null -ne $proc -and -not $proc.HasExited) { Stop-Process -Id $proc.Id -Force; ... }`）：
    - [ ] 只要 `$null -ne $proc`（或已知 `$parentPid`），**无条件**调用 `Stop-ProcessTree $parentPid`（不再以 `HasExited` 为前置条件）。
    - [ ] 调用 `$released = Wait-PortReleased 8084 10`（≤10s 有界窗口）。
    - [ ] 若 `$released -eq $false`：获取当前 `javaPid = Get-ListeningPid 8084`，输出中文错误（含 `parentPid`、`javaPid`、端口仍占用），设置失败退出码（如 `$exitCode = 1`），**绝不打印「Runner 验证实例已停止」或「已停止」**。
    - [ ] 若 `$released -eq $true`：输出 `parentPid=$parentPid javaPid=$javaPid portReleased=true` 与「Runner 验证实例已停止」。
  - [ ] **保留**现有清理项：遍历 `@($subId1,$subId2,$badId)` 删除 `backend/data/evidence/<id>` 本地目录；删除 `$outLog`/`$errLog`；按旧值恢复/删除 `ENGINE_MODE`/`SERVER_PORT`/`APP_ENV`。
  - [ ] **保留**脚本结尾「QA 清理提示：taskId=...; submissionIds=...」输出（详见任务 10）。
  - [ ] 若 `finally` 过程中需让脚本整体以非零码退出，采用 `exit $exitCode` 或设置 `$LASTEXITCODE`/`throw` 的既有风格，确保「端口仍占用」时进程退出码 ≠ 0。
  - [ ] **误杀防护**：`Stop-ProcessTree` 仅对 `$parentPid` 树操作；如额外显式清理 `$javaPid`，须先校验其为本次进程树后代（或依赖 `taskkill /T` 的树语义），**不得**按进程名批量 kill。
  - [ ] **保留所有既有断言不变**：并发两笔 SCORED、readme `AUTO_EVALUATED` 且满分、`autoScoredCount≥1`、`scoreAvailable=true`、其余指标不得出现 `AUTO_EVALUATED`、fixture 不存在 FAILED 且摘要含「示例项目不存在」、证据清单 ≥6（不删除、不削弱任何一条）。
- **验收标准**：`finally` 对本次进程树无条件整树清理；清理后 8084 释放为成功、仍占用则非零退出且无「已停止」文案；输出含 `parentPid`/`javaPid`/`portReleased`；环境变量恢复、证据目录清理、QA 提示、全部业务断言与 R1 版保持一致未被削弱。
- **依赖关系**：依赖任务 1（`Stop-ProcessTree`/`Wait-PortReleased`/`Get-ListeningPid`）、任务 2（启动前检查）；端到端实测见任务 14。
- **预期验证命令**：静态核对 `grep -n "Stop-ProcessTree\|Wait-PortReleased\|parentPid\|javaPid\|portReleased\|已停止\|QA 清理提示" scripts/verify-runner.ps1`；实际运行见任务 14。

---

## 二、问题 2（P0）：非法 APP_ENV 值不能绕过校验

> 目标：用白名单取代「非 prod 即放行」；`prod`/`dev` 合法，空/未设置按 prod fail-closed，未知值 fail-closed 并回显原值；同步修正头注释与实现一致。

### 任务 4：ProductionConfigValidator 白名单门禁改造

- **任务目标**：将 `validate(env, engineMode, jwtSecret)` 的「`!production` 直接 `return` 放行」改为白名单判定：仅 `dev` 放行（允许 mock）、`prod`/空值进入 prod 校验、其余任意值抛出含原始值的异常。
- **涉及文件**：`backend/src/main/java/com/skillproof/service/ProductionConfigValidator.java`
- **具体步骤**：
  - [ ] 在类中新增白名单常量（如 `public static final Set<String> SUPPORTED_ENVS = Set.of("prod","dev")` 或等价 `String[]`），供判定与文档引用。
  - [ ] 归一化并分支判定（保持方法签名 `static void validate(String env, String engineMode, String jwtSecret)` 不变）：
    - [ ] `normalizedEnv` 为空（null/空白）→ `production = true`（保持现有 fail-closed 语义）。
    - [ ] `"dev".equalsIgnoreCase(normalizedEnv)` → 直接放行（允许 mock），`return`。
    - [ ] `"prod".equalsIgnoreCase(normalizedEnv)` → `production = true`。
    - [ ] 其余（白名单外/未知值，含 `production`、`prd`、拼写错误）→ `throw new IllegalStateException("不支持的 APP_ENV=" + env)`（**回显原始 env 而非归一化值**）。
  - [ ] prod 分支保持现有校验不变：非 `runner` → 抛「禁止使用 Mock 评测引擎」；`jwtSecret` 空/默认串 → 抛；`trim().length() < MIN_JWT_SECRET_LENGTH(32)` → 抛。（逻辑等价保留，消息中文。）
  - [ ] 保持 `DEFAULT_JWT_SECRET`、`MIN_JWT_SECRET_LENGTH=32` 为 `public static final`（测试引用依赖）。
  - [ ] **不改** `application.yml` 中 `skillproof.env: ${APP_ENV:prod}`、`engine.mode: ${ENGINE_MODE:mock}`（默认 prod 保持 fail-closed）。
- **验收标准**：`dev` 放行、`prod`/空值走 prod 校验、`production`/`prd`/任意未知值均抛 `IllegalStateException` 且消息含「不支持的 APP_ENV=<原值>」；方法签名、常量可见性、默认配置不变；现有关联调用（`@PostConstruct check()`）无需改动。
- **依赖关系**：无前置；被任务 6 测试与任务 16 启动验证覆盖。
- **预期验证命令**：`cd backend && mvn -o -q test -Dtest=ProductionConfigValidatorTest`（任务 6 补充用例后应通过）。

### 任务 5：修正 ProductionConfigValidator 头注释过期描述

- **任务目标**：消除「本地/测试默认 APP_ENV=dev」与 `application.yml` 默认 `prod` 的矛盾，改为与实现一致的白名单/fail-closed 描述。
- **涉及文件**：`backend/src/main/java/com/skillproof/service/ProductionConfigValidator.java`
- **具体步骤**：
  - [ ] 将类头注释（约第 8-13 行）中「本地/测试默认 APP_ENV=dev，仍可用 mock 演示」替换为：「未设置/空值按 `prod` fail-closed 处理；仅显式 `APP_ENV=dev` 允许 mock；`APP_ENV` 仅支持白名单 `{prod, dev}`，其余值启动失败」。
  - [ ] 同步核对注释与任务 4 实现一致（默认 prod、须显式 dev、白名单）。
  - [ ] 不改动其他与实现一致的中文错误消息。
- **验收标准**：头注释不再出现「默认 dev」类过期表述，与 `application.yml`（默认 prod）及任务 4 实现一致。
- **依赖关系**：与任务 4 同文件，建议紧随其后；一致性由任务 9 文档核对覆盖。
- **预期验证命令**：`grep -n "dev\|prod\|白名单\|fail-closed" backend/src/main/java/com/skillproof/service/ProductionConfigValidator.java`（人工比对无矛盾）。

### 任务 6：补充/调整配置校验测试用例（不删除、不降低断言）

- **任务目标**：新增「未知值拒绝」用例，并保留/核对既有 6 用例全部断言不削弱，覆盖需求要求的全部矩阵。
- **涉及文件**：`backend/src/test/java/com/skillproof/service/ProductionConfigValidatorTest.java`
- **具体步骤**：
  - [ ] 新增 `@Test void unknownEnvIsRejected()`：分别 `assertThrows(IllegalStateException.class, () -> validate("production", "runner", "<强密钥>"))`、`validate("prd", "runner", "<强密钥>")`、`validate("PRODUCTION", ...)`、`validate("random-env", ...)`，并至少断言一次异常消息包含「不支持的 APP_ENV=」且回显原值（用 `assertTrue(ex.getMessage().contains("不支持的 APP_ENV=production"))` 等）。
  - [ ] **保留不动**既有 5/6 用例：`devMockIsAllowed`（dev+mock 允许）、`prodMockIsRejected`（prod+mock 拒绝）、`prodDefaultJwtSecretIsRejected`（默认/空拒绝）、`prodRunnerWithCustomSecretIsAllowed`（prod+runner+强密钥允许）、`blankEnvFailsClosedAsProd`（空/null+mock 拒绝、空+runner+强密钥允许）、`prodShortJwtSecretIsRejected`（短/31 拒绝、32 通过）。
  - [ ] 核对矩阵覆盖：`production/prd/未知值 → 抛错`；`dev+mock → 允许`；`prod+强密钥+runner → 允许`；`prod+短密钥 → 拒绝`；`空值+mock → 按 prod 拒绝`。
  - [ ] 不修改既有断言的强度（不把 `assertThrows` 改为 `assertDoesNotThrow`、不删除边界断言）。
- **验收标准**：新增 `unknownEnvIsRejected` 通过；既有 6 用例断言全部保留且通过；测试矩阵与需求 5.2 完全对应。
- **依赖关系**：依赖任务 4 白名单实现；执行由任务 11 `mvn -o -q test` 覆盖。
- **预期验证命令**：`cd backend && mvn -o -q test -Dtest=ProductionConfigValidatorTest`。

---

## 三、问题 3（P1）：awaitPump 超时与 trim/保存日志并发

> 目标：trim/读取/保存前确保 pump 不再写入；超时先关闭子进程输入流解除阻塞再有限等待；仍无法收尾则本次评测失败并给出原因，不保存不完整日志冒充成功；正常路径日志完整性与 1MB 上限不变；超时/仍存活分支可测试；`PUMP_THREADS` 异常路径无残留。

### 任务 7：重构 awaitPump / pumpLog 收尾逻辑（诚实失败 + 可测试内核）

- **任务目标**：抽取可测试内核 `awaitPumpInternal`，使超时先关闭输入流解除阻塞、再有限等待、仍存活抛 `RunnerException`；`pumpLog` 与 `awaitPump` 的 `finally` 幂等清理 `PUMP_THREADS`；主路径在 `trim`/`saveArtifacts` 前使用严格版。
- **涉及文件**：`backend/src/main/java/com/skillproof/service/RunnerEvaluationEngine.java`
- **具体步骤**：
  - [ ] 新增 `static boolean awaitPumpInternal(Process process, long timeoutMs, java.util.function.Consumer<Process> unblock)`：
    - [ ] `PUMP_THREADS.remove(process)` 取线程；`process` 或线程为空视为已收尾返回 `true`。
    - [ ] 先 `pump.join(timeoutMs)`；若 `pump.isAlive()`：调用 `unblock.accept(process)`（主路径注入「关闭输入流」），再 `pump.join(remaining)`（再次有界等待，remaining 需为正的有界值，不得无限）。
    - [ ] 返回 `!pump.isAlive()`；在 `finally` 中幂等 `PUMP_THREADS.remove(process)`。
    - [ ] `InterruptedException` → `Thread.currentThread().interrupt()` 并按「未收尾」处理（返回 false）。
  - [ ] 新增 `static void closeProcessInputQuietly(Process process)`：`try { process.getInputStream().close(); } catch (Exception ignore) {}`。
  - [ ] 改写 `static void awaitPump(Process process, long timeoutMs)`（**保持 `void` 签名不变**，现有测试以 `void` 调用兼容）为严格版：调用 `awaitPumpInternal(process, timeoutMs, RunnerEvaluationEngine::closeProcessInputQuietly)`；若返回 `false` → `throw new RunnerException("Runner 日志线程无法收尾：pid=" + process.pid() + "，为避免保存不完整日志，本次评测失败")`（中文）。
  - [ ] 在 `pumpLog` 的 `finally` 中幂等 `PUMP_THREADS.remove(process)`（与 `awaitPump` 双保险），确保异常/超时路径无残留映射。
  - [ ] 核对主路径时序：预览 server `killProcessTree(server) → awaitPump(server, PUMP_JOIN_TIMEOUT_MS) → trim(consoleLog) → saveArtifacts`（约 143-150 行）；`runCommand`（约 249、253 行）、`runProcess`（约 360、364 行）在 `waitFor`/kill 后调用 `awaitPump`——严格版失败即抛 `RunnerException`，由 `evaluateAsync` 捕获 `markFailed`，**不进入 `saveArtifacts`**。
  - [ ] 核对 `finally` 兜底调用（约 185-190 行）：进程已 kill 后 `awaitPump` 若抛异常不应掩盖主异常——如需，兜底路径捕获 `RunnerException` 仅 `log.warn`（宽松语义），不改变「主路径严格失败」的行为。
  - [ ] 保持 `LOG_BYTE_LIMIT=1_048_576L`、`PUMP_JOIN_TIMEOUT_MS=15_000L` 常量值不变；不突破 `RUNNER_TIMEOUT_SECONDS=150s`。
- **验收标准**：超时后先关闭输入流再有限等待；仍存活抛 `RunnerException`（评测失败、不保存不完整日志冒充成功）；`awaitPump` 签名仍为 `static void`；`PUMP_THREADS` 在成功/超时/异常路径均被清理；正常路径日志完整性与 1MB 上限不变。
- **依赖关系**：无前置；被任务 8 测试覆盖；既有 `RunnerLogPumpTest` 两用例（正常尾部完整、1MB 截断提示）须继续通过。
- **预期验证命令**：`cd backend && mvn -o -q test -Dtest=RunnerLogPumpTest`（任务 8 补充用例后）；正常路径两用例不得回归。

### 任务 8：补充 awaitPump 超时/仍存活分支的可重复测试（不依赖偶然时序）

- **任务目标**：为「超时/仍存活 → 收尾失败」分支提供稳定可复现的测试，验证返回 `false`（或严格版抛 `RunnerException`），且不削弱既有两用例。
- **涉及文件**：`backend/src/test/java/com/skillproof/service/RunnerLogPumpTest.java`
- **具体步骤**：
  - [ ] 新增用例（如 `awaitPumpReturnsFalseWhenPumpStillAlive`）：构造一个可控场景使 pump 在短超时内仍存活——优先方案：注入**空 unblock**（`p -> {}`）到 `awaitPumpInternal(process, 短超时如 500ms, p -> {})`，断言返回 `false`；通过自定义 `Process` 桩或一个不结束的受控 `Thread` + `PUMP_THREADS` 登记实现，确保**不依赖真实时序抖动**。
  - [ ] 备选方案：对真实 node 长驻进程调用 `awaitPumpInternal(process, 短超时, 空unblock)` 断言 `false`；若依赖 node，用 `Assumptions` 与既有 `startOrSkip` 一致地「无 node 则跳过、不伪造」。
  - [ ] 可追加一个用例验证「注入真实关闭输入流 unblock 后能收尾返回 true」以覆盖解除阻塞路径（可选）。
  - [ ] **保留不动** `pumpWaitsSoTailIsComplete`（尾部 `TAIL_COMPLETE_MARKER_9f3a` 完整、join 后大小稳定、无截断提示）与 `pumpTruncatesBeyondLimitWithCompleteNotice`（含「后续输出已截断」、join 后稳定），断言一字不削弱。
  - [ ] 核对「`PUMP_THREADS` 无残留」：可在用例中通过反射或包内可见方法断言异常路径后映射已清理（若不便直接断言，按设计以「`awaitPumpInternal` 的 `finally` 幂等 remove」+ 代码审查说明，勿伪造）。
- **验收标准**：新增超时/仍存活用例稳定通过（不依赖偶然时序，或以 assume 诚实跳过并注明）；返回 `false`/抛 `RunnerException` 的「无法收尾即失败」语义被覆盖；既有两用例原样保留并通过。
- **依赖关系**：依赖任务 7 的 `awaitPumpInternal`；执行由任务 11 覆盖。
- **预期验证命令**：`cd backend && mvn -o -q test -Dtest=RunnerLogPumpTest`。

---

## 四、问题 4（P2）：文档与 QA 数据清理

> 目标：README 测试数量更新为实测值；统一 README、代码注释、脚本关于 APP_ENV 默认值与日志超时的描述；脚本结束输出 taskId/submissionIds/清理提示；README 写清数据库 QA 记录人工清理方法与本轮 QA 数据留痕。

### 任务 9：README 测试数量与描述一致性更新

- **任务目标**：消除 README 过期「共 19 例」，使测试数量、日志超时行为、APP_ENV 默认值描述与实现/实测一致。
- **涉及文件**：`README.md`
- **具体步骤**：
  - [ ] 将 `README.md:239`「新增后端单元测试（`mvn -o test`，共 19 例）」中的数量更新为实际执行数（基线 62 + 本轮新增用例，**最终数值以任务 11 `mvn -o -q test` 实测为准**；先按预估更新、实测后回填），并确保全文不再出现「共 19 例」。
  - [ ] 核对/统一日志超时描述（约 280、283 行）：补全「pump 有界等待 + 超时诚实失败（无法收尾则本次评测失败，不保存不完整日志冒充成功）」，与任务 7 实现一致。
  - [ ] 核对 `APP_ENV` 默认值描述（约 88、277 行）为「默认 prod、须显式 dev、白名单仅 {prod, dev}」，与任务 4/5 一致。
  - [ ] 核对「测试数量」出现处（239、249、284）互不矛盾，最终统一为本轮实测值。
  - [ ] 不删除 README 中「本轮明确未实现」清单，如实保留。
- **验收标准**：README 全文无「共 19 例」；出现的测试数量与本轮 `mvn -o -q test` 实测一致；日志超时与 APP_ENV 描述与代码一致，无过期/矛盾表述。
- **依赖关系**：最终数值依赖任务 11 实测结果；如实测与预填不同须回填本任务。
- **预期验证命令**：`grep -n "19 例\|19例\|62\|APP_ENV\|超时\|LOG_BYTE_LIMIT" README.md`（人工比对）。

### 任务 10：脚本结束输出 QA 标识 + README 数据库清理说明与本轮 QA 数据留痕

- **任务目标**：`verify-runner.ps1` 结束时明确输出本次 `taskId`、`submissionIds` 与人工清理提示；README 写明数据库 QA 记录人工清理方法，并记录本轮 QA 数据（`taskId=19`，`submissionIds=45,46,47`）与误删提示。
- **涉及文件**：`scripts/verify-runner.ps1`、`README.md`
- **具体步骤**：
  - [ ] 核对/完善 `verify-runner.ps1` `finally` 末尾「QA 清理提示：taskId=...; submissionIds=...」输出（现有约 219-222 行），确保包含本次 `taskId` 与 `submissionIds`（含失败路径 `badId`）与「本地 MySQL 中的 QA 任务/提交记录需人工删除（脚本不自动清理数据库）」中文提示；随任务 3 的 `parentPid/javaPid/portReleased` 一并输出。
  - [ ] 在 README「Runner 端到端验收」或「遗留问题修复」章节补充「数据库 QA 记录人工清理方法」：说明脚本不删库、仅清理本地 `data/evidence/<submissionId>`；给出按 `taskId`/`submissionId` 定向清理的人工步骤（如通过数据库客户端按主键精确删除任务/提交/证据记录）。
  - [ ] 在 README 记录**本轮 QA 数据留痕**：`taskId=19`，`submissionIds=45、46、47`；明确提示「勿误删原业务数据，仅按上述标识定向清理；再次运行 smoke 会生成新 ID，需另行记录」。
  - [ ] 不改脚本既有断言与清理范围（仅本地证据目录），不新增数据库删除 API。
- **验收标准**：脚本正常结束打印 `taskId`/`submissionIds`/清理提示；README 含可执行的数据库 QA 人工清理说明；README 明确列出 `taskId=19`、`submissionIds=45/46/47` 与「勿误删原业务数据、再次运行记录新 ID」提示。
- **依赖关系**：依赖任务 3 脚本结构；最终 `taskId/submissionIds` 以任务 14 实际运行结果为准并回填本轮记录。
- **预期验证命令**：`grep -n "QA 清理提示\|taskId\|submissionIds" scripts/verify-runner.ps1`；`grep -n "QA\|taskId=19\|45\|46\|47\|人工清理\|误删" README.md`（人工比对）。

---

## 五、完整构建与验证（必须实际执行，禁止伪造）

> 原则：以下命令必须真实运行并记录真实输出/退出码；失败如实记录并修复后重跑，不得以跳过/伪造替代。环境不具备项须如实标注「环境不具备」。

### 任务 11：后端单元测试全量执行

- **任务目标**：实际运行后端全部单元测试，确认全部通过、记录实际测试数并把真实数字回填 README。
- **涉及文件**：`backend/`（`src/test` 全部）、`README.md`（数字回填）
- **具体步骤**：
  - [ ] 执行 `cd backend && mvn -o -q test`。
  - [ ] 记录 `tests run`、`failures`、`errors`、`skipped` 实际值；确认退出码为 0。
  - [ ] 若 `RunnerLogPumpTest` 因 Node 缺失被 `Assumptions` 跳过，如实记录原因；若因断言失败则修复后重跑（不删测试、不降断言）。
  - [ ] 将实测测试数与 README 预填值比对，不一致则回到任务 9 回填真实值。
- **验收标准**：`mvn -o -q test` 退出码 0；`failures=0`、`errors=0`；`skipped` 仅来自 Node 缺失的 assume（如实说明）；README 测试数与实测一致。
- **依赖关系**：依赖任务 4-8 实现完成；为任务 9 数字回填、任务 13 打包提供稳定源码。
- **预期验证命令**：`cd backend && mvn -o -q test`。

### 任务 12：前端生产构建

- **任务目标**：实际运行前端生产构建，确认本轮改动不破坏编译。
- **涉及文件**：`frontend/`
- **具体步骤**：
  - [ ] 执行 `cd frontend && npm run build`。
  - [ ] 记录构建结果（预期约 116 modules）与退出码。
  - [ ] 若失败定位并修复（仅限本需求相关），重跑至通过。
- **验收标准**：`npm run build` 退出码 0、构建成功、无编译错误。
- **依赖关系**：可与任务 11 并行；不影响后端打包。
- **预期验证命令**：`cd frontend && npm run build`。

### 任务 13：后端打包与 jar 时效核对

- **任务目标**：实际打包生成可运行 jar，并确认 `target/skillproof-backend.jar` 修改时间晚于本轮所有源码/脚本修改时间（避免测到旧代码）。
- **涉及文件**：`backend/target/skillproof-backend.jar`、`backend/src/main`、`backend/pom.xml`
- **具体步骤**：
  - [ ] 执行 `cd backend && mvn -o -q -DskipTests package`。
  - [ ] 记录 `target/skillproof-backend.jar` 的 `LastWriteTime`。
  - [ ] 对比 `backend/src/main` 与 `backend/pom.xml` 最新修改时间，确认 jar 不早于源码；若早于则重新打包。
- **验收标准**：jar 生成成功；jar `LastWriteTime` ≥ `backend/src/main` 与 `pom.xml` 最新修改时间。
- **依赖关系**：依赖任务 11 通过（源码稳定）；为任务 14 提供新 jar。
- **预期验证命令**：`cd backend && mvn -o -q -DskipTests package`；随后 `powershell -Command "Get-Item backend/target/skillproof-backend.jar | Select LastWriteTime"` 与源码时间比对。

### 任务 14：verify-runner.ps1 端到端验收 + 8084 端口释放检查

- **任务目标**：实际运行端到端验收，验证 Runner 成功路径、失败路径、进程树清理、8084 释放与输出字段；结束后确认无残留。
- **涉及文件**：`scripts/verify-runner.ps1`、后端运行实例、`backend/data/evidence/`、`backend/target/skillproof-backend.jar`
- **具体步骤**：
  - [ ] 执行 `powershell -ExecutionPolicy Bypass -File scripts/verify-runner.ps1`。
  - [ ] 记录 `health`：`engineMode=runner`、`runnerEnabled=true`、capabilities 含「README 检查」。
  - [ ] 记录并发两笔 SCORED、readme 满分且 `autoScoredCount≥1`、`scoreAvailable=true`、证据 ≥6（截图 3 张 + build.log/console.log/test-report.txt）。
  - [ ] 记录失败路径：`fixture://does-not-exist` 状态 FAILED 且摘要含「示例项目不存在」。
  - [ ] 记录脚本输出：`parentPid`、`javaPid`、`portReleased=true`、`taskId`、`submissionIds` 与 QA 清理提示。
  - [ ] **脚本结束后**检查端口释放：`powershell -Command "Get-NetTCPConnection -LocalPort 8084 -State Listen -ErrorAction SilentlyContinue"` 结果为空。
  - [ ] **检查无残留 Java 进程**：`powershell -Command "Get-CimInstance Win32_Process -Filter \"Name='java.exe'\" | Where-Object { $_.CommandLine -like '*skillproof-backend.jar*' }"` 结果为空。
  - [ ] 若因本地 MySQL/浏览器缺失无法运行，如实标注「环境不具备」，不得伪造通过。
  - [ ] 记录本次实际 `taskId`/`submissionIds` 并回填任务 10 的 README 留痕（与 `taskId=19`、`45,46,47` 区分说明）。
- **验收标准**：health/fixture/证据断言全部通过；脚本结束后 8084 无监听、无残留 `skillproof-backend.jar` Java 进程；输出含 `parentPid`/`javaPid`/`portReleased`/`taskId`/`submissionIds` 与清理提示；重跑不因端口占用失败（幂等）。
- **依赖关系**：依赖任务 3 脚本改造、任务 13 新 jar、任务 10 输出完善；依赖本地 MySQL/node/npm/浏览器。
- **预期验证命令**：`powershell -ExecutionPolicy Bypass -File scripts/verify-runner.ps1`；随后端口与进程检查命令（见上）。

### 任务 15：8084 端口占用场景验证（探测不杀 + 非零退出）

- **任务目标**：验证「启动前 8084 被占用 → 脚本非零退出、打印占用错误、不终止既有进程」。
- **涉及文件**：`scripts/verify-runner.ps1`
- **具体步骤**：
  - [ ] 先占用 8084：启动一个本地监听（如 `Start-Process` 一个监听 8084 的简单 HTTP 服务或 `node` 脚本），记录其 PID。
  - [ ] 运行 `powershell -ExecutionPolicy Bypass -File scripts/verify-runner.ps1`。
  - [ ] 断言：脚本以非零退出码结束；输出含「端口 8084」「占用」及占用 PID 的中文提示；**未启动后端**。
  - [ ] 断言：先前占用 8084 的进程仍存活（未被终止）。
  - [ ] 结束后释放测试占用进程，确认 8084 再次空闲（为后续重跑做准备）。
  - [ ] 记录实际退出码与关键输出。
- **验收标准**：占用场景脚本非零退出且未杀既有进程；提示含端口号与占用 PID；释放后 8084 空闲。
- **依赖关系**：依赖任务 2 启动前检查；不依赖后端 jar（在启动前即退出）。
- **预期验证命令**：手动占用 8084 后 `powershell -ExecutionPolicy Bypass -File scripts/verify-runner.ps1; echo "exit=$LASTEXITCODE"`，并检查既有占用进程存活。

### 任务 16：非法 APP_ENV 启动验证矩阵

- **任务目标**：以单元测试为主、jar 级抽样为辅，证明非法/未知 `APP_ENV` 不可绕过、`dev+mock` 允许、`prod+强密钥+runner` 允许、`prod+短密钥` 拒绝、空值+mock 按 prod 拒绝。
- **涉及文件**：`backend/target/skillproof-backend.jar`、`backend/src/test/.../ProductionConfigValidatorTest.java`（权威证据）
- **具体步骤**：
  - [ ] **权威证据（单元测试）**：确认任务 6 的 `ProductionConfigValidatorTest` 全绿，覆盖 `production`/`prd`/未知值抛错、`dev+mock` 允许、`prod+runner+强密钥` 允许、`prod+短密钥(31/短)` 拒绝、空/null+`mock` 拒绝；以此作为配置校验矩阵的**主证据**。
  - [ ] **jar 级抽样（快速失败场景）**：以环境变量启动 jar，验证在 `@PostConstruct` 阶段即失败并打印中文异常、进程非零退出（fail-closed 在连接业务前置校验）：
    - [ ] `APP_ENV=production`（任意 ENGINE_MODE）→ 启动失败，日志含「不支持的 APP_ENV=production」。
    - [ ] `APP_ENV=prd` → 启动失败，日志含「不支持的 APP_ENV=prd」。
    - [ ] 未设 `APP_ENV` 且 `ENGINE_MODE=mock` → 启动失败，含「禁止使用 Mock 评测引擎」。
    - [ ] `APP_ENV=prod` + `ENGINE_MODE=runner` + 短密钥 → 启动失败，含 JWT 密钥不合规。
  - [ ] **对照组**：`APP_ENV=dev` + `ENGINE_MODE=mock` → 通过配置校验（可正常启动到健康检查；如需 DB 具备）。`APP_ENV=prod` + `ENGINE_MODE=runner` + 强密钥(≥32) → 通过配置校验（单元测试已证 `assertDoesNotThrow`；jar 级如受 DB 限制无法完整启动，如实标注「配置校验通过、完整启动受环境限制」）。
  - [ ] 若 jar 级启动因 DB/端口等环境因素无法稳定复现异常消息，如实标注并以单元测试为权威证据，**不得伪造**启动结果。
  - [ ] 记录每条命令的环境变量、实际退出码与关键日志摘要。
- **验收标准**：`production`/`prd`/未知值均被拒绝且消息含「不支持的 APP_ENV=<值>」；`dev+mock` 允许；`prod+强密钥+runner` 允许；`prod+短密钥` 拒绝；空值+mock 拒绝。矩阵与需求 5.2 完全对应；证据来源（单测/jar 级）明确记录。
- **依赖关系**：依赖任务 4/5/6 实现与任务 13 的 jar。
- **预期验证命令**（示例，Windows cmd）：
  - `cd backend && set "APP_ENV=production" && java -jar target/skillproof-backend.jar`（预期失败，含「不支持的 APP_ENV=production」）
  - `cd backend && set "APP_ENV=prd" && java -jar target/skillproof-backend.jar`（预期失败）
  - `cd backend && set "ENGINE_MODE=mock" && java -jar target/skillproof-backend.jar`（未设 APP_ENV，预期失败）
  - `cd backend && set "APP_ENV=dev" && set "ENGINE_MODE=mock" && java -jar target/skillproof-backend.jar`（预期通过配置校验）
  - 权威：`cd backend && mvn -o -q test -Dtest=ProductionConfigValidatorTest`

---

## 六、总体验收清单

> 全部勾选方可视为本轮收尾修复完成；未勾选项须在最终报告「遗留问题」中如实列出（不得写成已完成）。

- [ ] **问题 1（P0）**：启动前 8084 占用检查存在（占用则非零退出且不杀既有进程）；`finally` 无论 `HasExited` 真假均整树清理本次进程树；清理后 `Wait-PortReleased` 确认 8084 释放，仍占用则非零退出且不打印「已停止」；输出区分 `parentPid`/`javaPid`/`portReleased`；只终止本次进程树；重跑 8084 无监听、无残留 `skillproof-backend.jar` Java 进程（任务 1、2、3、14、15）。
- [ ] **问题 2（P0）**：`APP_ENV` 白名单 `{prod, dev}`；空值按 prod fail-closed；`production`/`prd`/未知值抛「不支持的 APP_ENV=<值>」；`dev+mock` 允许；`prod+runner+强密钥` 允许；`prod+短密钥` 拒绝；空值+mock 拒绝；头注释过期描述已修正（任务 4、5、6、16）。
- [ ] **问题 3（P1）**：超时先关闭进程输入流解除阻塞再有限等待，仍存活抛 `RunnerException` 致评测失败、不保存不完整日志冒充成功；`pumpLog`/`awaitPump` 异常路径 `PUMP_THREADS` 无残留；正常路径日志完整性与 1MB 上限不变；超时/仍存活分支有可重复测试且不依赖偶然时序（任务 7、8、11）。
- [ ] **问题 4（P2）**：README 无「共 19 例」且测试数与实测一致；README/代码注释/脚本关于 APP_ENV 默认值与日志超时描述一致；脚本结束输出 `taskId`/`submissionIds`/清理提示；README 含数据库 QA 人工清理方法与 `taskId=19`、`submissionIds=45,46,47` 留痕及误删提示（任务 9、10）。
- [ ] **后端测试**：`mvn -o -q test` 通过（0 failure、0 error，skipped 仅 Node 缺失 assume 并如实说明），实际测试数已回填 README（任务 11）。
- [ ] **前端构建**：`npm run build` 通过、无编译错误（任务 12）。
- [ ] **打包**：`mvn -o -q -DskipTests package` 成功，`target/skillproof-backend.jar` 晚于本轮所有源码/脚本修改时间（任务 13）。
- [ ] **端到端验收**：`scripts/verify-runner.ps1` 通过（health=runner、并发 SCORED、readme 满分、fixture FAILED、证据 ≥6）；结束后 8084 无监听、无残留 `skillproof-backend.jar` Java 进程；输出 `parentPid`/`javaPid`/`portReleased`/`taskId`/`submissionIds` 与清理提示（任务 14）。
- [ ] **端口占用场景**：先占用 8084 后运行脚本 → 非零退出、打印占用错误、未终止既有进程（任务 15）。
- [ ] **非法 APP_ENV**：单测证明 `production`/`prd`/未知值拒绝、`dev+mock` 允许、`prod+强密钥+runner` 允许、`prod+短密钥` 拒绝、空值+mock 拒绝；jar 级抽样佐证快速失败（任务 16）。
- [ ] **合规**：未回退第一轮已完成修复与测试；未删除测试、未降低断言；未改无关页面/API，接口字段只增不删（全程）。
- [ ] **范围外（不得视为已完成）**：华为云 ECS/CCE 部署、Linux/浏览器适配、OBS/Redis/CodeArts、Docker/低权限沙箱、真实 SSIM/Playwright/ESLint/Lighthouse 自动评分确认未纳入本轮且文档标注「未实现」。
- [ ] **交付报告**：按编号说明改动文件、验证命令、实际输出、遗留问题；未实施项明确列为「未完成/受限」，不以「已完成」表述。