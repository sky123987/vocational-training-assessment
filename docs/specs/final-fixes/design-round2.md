# SkillProof 收尾修复（第二轮）· 技术设计文档（design-round2.md）

> 本文档为第二阶段「实现方案创建（第二轮）」产出，输入为 `docs/specs/final-fixes/requirements-round2.md`，并参考基线 `design.md`、`tasks.md` 与实际源码现状。所有现状结论均来自**实际读取源码**。
> 本轮范围：问题 1（P0 验收脚本子进程清理）、问题 2（P0 非法 `APP_ENV` 绕过配置校验）、问题 3（P1 `awaitPump` 超时与日志收尾并发）、问题 4（P2 文档与 QA 数据清理说明）。
> 明确不做：华为云 ECS/CCE 部署、Linux/ECS 浏览器适配、OBS/Redis/CodeArts 对接、Docker/低权限沙箱、真实 SSIM/Playwright/ESLint/Lighthouse 自动评分；不重写 AI 复盘/Rubric 编辑器/JWT 吊销逻辑；不伪造验收结果。

## 现状核对结论

第一轮五大修复已落地并有测试，但经逐文件比对需求，第二轮四项问题在存量代码中**仍存在可复现缺陷**（非全新功能，属定向修复/扩展）：

| 问题 | 关键缺陷根因（已读源码确认） | 结论 |
| --- | --- | --- |
| 问题 1（P0）`verify-runner.ps1` | `finally` 仅 `!HasExited` 时 `Stop-Process -Id $proc.Id -Force`（单进程、父已退出即跳过、不杀子孙）；无启动前 8084 占用检查、无清理后端口释放确认、无父/Java PID/端口状态区分输出 | 需扩展 |
| 问题 2（P0）`ProductionConfigValidator` | `!production` 时直接 `return`，导致 `production`/`prd`/未知值被放行并可 `mock` 启动（绕过）；头注释称「本地/测试默认 dev」与 `application.yml` 默认 `prod` 矛盾 | 需修复 |
| 问题 3（P1）`RunnerEvaluationEngine.awaitPump` | 超时后仅 `log.warn + interrupt()`，`interrupt` 无法解除 `in.read()` 阻塞；主流程继续 `trim`/`saveArtifacts`，存在并发写坏/截断与「不完整日志冒充成功」风险；异常路径无线程 join 兜底 | 需修复 |
| 问题 4（P2）文档/注释/脚本 | `README.md:239` 残留「共 19 例」（实测 `@Test` 当前 62 个）；日志超时描述未体现「诚实失败」；缺 `taskId=19 / submissionIds=45,46,47` QA 数据说明 | 需修复 |

> 测试基线：经 `grep -c @Test` 统计，当前测试类共 **62** 个 `@Test`；`backend/src/test/resources/application.properties` 显式 `skillproof.env=dev`、`skillproof.engine.mode=mock`；`RunnerException` 为 `RuntimeException`。本轮新增用例后总数会上升，README 最终数值以 `mvn -o -q test` 实测为准。

---

# 一、需求与存量功能关系分析

本章明确第二轮需求与现有代码的关系，作为增量设计基础。逐项对比均给出具体文件/行号依据。

## 1.1 需求功能与存量功能对比

### 1.1.1 已实现功能

以下为需求中**已存在且行为正确**的部分（本轮保持不回退）：

| 需求功能 | 存量功能 | 代码位置 | 匹配度 |
| --- | --- | --- | --- |
| 脚本启动前校验 jar 晚于 `src/main` 与 `pom.xml`，过期拒绝 | `$jarInfo.LastWriteTime < $newestTime` 抛错并提示重打包 | `scripts/verify-runner.ps1:71-87` | 100% |
| 脚本显式设 `APP_ENV=dev`/`ENGINE_MODE=runner`/`SERVER_PORT=8084` 并在 finally 恢复 | `$env:*` 设置与 `finally` 还原/删除 | `scripts/verify-runner.ps1:102-105,215-217` | 100% |
| 脚本保留并发成功、README 满分、fixture 不存在 FAILED、证据 ≥6 断言 | `Assert-RunnerSuccess` 等 | `scripts/verify-runner.ps1:127-198` | 100% |
| 脚本结束输出 `taskId`/`submissionIds` 与 QA 清理提示 | finally 输出 QA 清理提示 | `scripts/verify-runner.ps1:219-222` | 100% |
| 空/null `APP_ENV` 按 prod fail-closed（拒绝 mock） | `normalizedEnv.isEmpty() → production=true` | `ProductionConfigValidator.java:38-43`；`ProductionConfigValidatorTest.java:36-46` | 100% |
| prod 强制 `ENGINE_MODE=runner` | 非 runner 抛 `IllegalStateException` | `ProductionConfigValidator.java:44-47` | 100% |
| prod 下 JWT 拒绝空/内置默认串/短于 32 字符 | 空/默认拒绝 + `MIN_JWT_SECRET_LENGTH=32` | `ProductionConfigValidator.java:35,48-55` | 100% |
| 显式 `dev` 允许 `mock`（本地/测试） | `devMockIsAllowed` 用例 | `ProductionConfigValidatorTest.java:10-14`（行为正确） | 100% |
| 日志上限单常量 1MB，`pumpLog` 与 `trim` 共用 | `LOG_BYTE_LIMIT=1_048_576L` | `RunnerEvaluationEngine.java:51,405-434,792-797` | 100% |
| pump 线程与 Process 关联登记 | `PUMP_THREADS`（`ConcurrentHashMap`） | `RunnerEvaluationEngine.java:55,397-400,444` | 100% |
| 预览 server `kill → awaitPump → trim → saveArtifacts` 时序 | `evaluateAsync` 主路径 | `RunnerEvaluationEngine.java:143-150` | 100% |
| 日志 pump 尾部完整性/超限截断提示可重复测试 | `RunnerLogPumpTest` 两用例 | `backend/src/test/java/com/skillproof/service/RunnerLogPumpTest.java:24-85` | 100% |
| `awaitPump` 有界等待（不无限阻塞） | `pump.join(timeoutMs)`，15s 有界 | `RunnerEvaluationEngine.java:53,440-457` | 50%（有界正确；超时处理不诚实，详见 1.1.2） |
| README 记录 62 测试与日志上限统一说明（部分处） | README:249/284/280 | `README.md:249,280,284` | 75%（与实现一致，但 239 行仍残留「19 例」） |

### 1.1.2 需要扩展的功能

以下为需求与存量代码**部分匹配、需在现有基础上改造**的部分，含差异说明与扩展方向：

| 需求功能 | 存量功能 | 差异说明 | 扩展方向 |
| --- | --- | --- | --- |
| 启动前 8084 端口占用检查（占用即失败、不杀既有进程） | 无任何端口占用检查 | 输入输出差异：缺前置端口探测；启动会与既有服务冲突 | `verify-runner.ps1` 启动后端前 `Get-NetTCPConnection -LocalPort 8084 -State Listen` 判定，占用则中文报错并非零退出，**不终止既有进程** |
| 退出时清理整个进程树（HasExited 真假均适用） | `finally` 仅 `!HasExited` 时 `Stop-Process -Id $proc.Id -Force` | 业务逻辑差异：父进程已退出即跳过清理；仅杀单 PID 不递归子孙；Spring Boot 派生的 node 预览/截图子进程与可能的 Java 子进程残留 | 无论 `HasExited` 均执行 `taskkill /PID <pid> /T /F`（或 `Win32_Process` 子孙自底向上遍历）；只终止本次启动进程树 |
| 清理后确认 8084 释放（仍占用则非零退出、不打印「已停止」） | 无等待与校验 | 边界条件差异：无释放判定窗口，端口残留无人感知 | 清理后有界轮询（如 ≤10s）`Get-NetTCPConnection`，仍监听则写错误 + 非零退出码，**不输出「已停止」** |
| 输出区分父 PID、监听 8084 的 Java PID、最终端口状态 | 仅输出退出码/单 `pid` | 输出差异：无 Java PID 与端口状态 | 分别打印 `parentPid`、`javaPid`（`Get-NetTCPConnection.OwningProcess`）、`portReleased` |
| APP_ENV 采用白名单 `{prod, dev}`，未知值拒绝 | 任意非空非 `prod` 值 `return` 放行 | 安全性差异：`production`/`prd`/拼写错误均被放行且允许 mock（绕过） | 白名单判定：空→prod；`dev`→放行；`prod`→prod；其余抛「不支持的 APP_ENV=$\{值\}」 |
| 头注释与实现一致（默认 prod、须显式 dev） | 头注释称「本地/测试默认 APP_ENV=dev」 | 文档差异：与 `application.yml:32` 默认 `prod` 矛盾 | 修正头注释为「未设置/空值按 prod fail-closed，须显式 `APP_ENV=dev` 才允许 mock」 |
| 补充「未知值拒绝」测试用例 | `ProductionConfigValidatorTest` 6 用例缺未知值 | 覆盖差异：无 `production`/`prd`/未知值拒绝断言 | 新增 `unknownEnvIsRejected`（含 `production`/`prd`/随机串） |
| `awaitPump` 超时先关闭输入流解除阻塞、再有限等待、仍活则失败 | 超时仅 `log.warn + interrupt()` | 业务逻辑差异：`interrupt` 对阻塞 `in.read()` 无效；不关闭输入流；不告知调用方失败；后续 `trim`/`saveArtifacts` 仍继续 | 超时→`close(process.getInputStream())` 解除阻塞→再 `join(remaining)`→仍存活抛 `RunnerException` 致评测失败（不保存不完整日志） |
| pump 映射在超时/异常路径无残留且分支可测试 | `PUMP_THREADS.remove` 在 `awaitPump` 开头移除，但线程可能仍活；分支不可单独测 | 约束差异：异常路径无线程 join 兜底，超时分支不可稳定复现 | `pumpLog` 与 `awaitPump` finally 幂等 `remove`；抽 `static boolean awaitPumpInternal(Process,long,Consumer<Process>)` 供测试验证成功/失败分支 |
| README「共 19 例」更新为实际测试数 | `README.md:239`「共 19 例」 | 数值差异：与实测 62（本轮后更高）矛盾 | 更新为本轮实测值（基线 62 + 新增用例，以 `mvn -o -q test` 为准） |
| 统一日志超时描述（有界等待 + 诚实失败） | `README.md:280` 仅描述「有界等待」 | 文案差异：未体现「超时诚实失败、不冒充成功」 | 补全与实现一致的行为描述 |
| QA 数据留痕与清理说明（taskId=19/submissionIds=45,46,47） | README 仅通用清理提示 | 内容差异：未记录本轮遗留 QA 标识与误删提示 | README 增加本轮 QA 数据标识、人工清理方法与「勿误删原业务数据、再次运行记录新 ID」 |

### 1.1.3 需要新增的功能或接口

按模块分组列出本轮**完全没有对应实现**的功能点（含输入/输出/核心逻辑与依赖关系）：

**（A）验收脚本 `verify-runner.ps1`（问题 1）**
- `Test-PortFree(port)`：输入端口号，输出布尔（无 `Listen` 即空闲）；核心逻辑 `Get-NetTCPConnection -LocalPort $port -State Listen -ErrorAction SilentlyContinue`；无外部依赖。
- `Get-ListeningPid(port)`：输出监听该端口的 `OwningProcess`（无则 `$null`）；依赖操作系统 TCP 子系统。
- `Stop-ProcessTree(pid)`：输入父 PID，输出无；核心逻辑优先 `taskkill /PID <pid> /T /F`，失败回退 `Get-CimInstance Win32_Process` 递归子孙自底向上 `Stop-Process`；仅作用于给定 PID 及后代，避免误杀。
- `Wait-PortReleased(port, timeoutSec)`：输入端口与窗口，输出布尔（窗口内释放为 `$true`）；有界轮询，禁止无限等待。
- 与既有断言函数 `Assert-RunnerSuccess` 的依赖：清理阶段在其之后、`finally` 内执行。

**（B）`ProductionConfigValidator`（问题 2）**
- 环境白名单常量 `SUPPORTED_ENVS`（`prod`、`dev`）；输入 `env`，输出归一化环境或抛错；核心逻辑 `null/空白→prod`、忽略大小写匹配 `dev`/`prod`、其余抛「不支持的 APP_ENV=$\{原始值\}」；无外部依赖。
- 与 `@PostConstruct check()` 的依赖：启动期调用，失败即 fail-closed。

**（C）`RunnerEvaluationEngine`（问题 3）**
- `static boolean awaitPumpInternal(Process, long, Consumer<Process> unblock)`：输入进程、超时、解除阻塞动作，输出「是否已收尾（`!pump.isAlive()`）」；供主路径与测试复用。
- `closeProcessInputQuietly(Process)`：关闭子进程输入流以解除 pump 阻塞，吞掉异常。
- 与 `pumpLog`（`pumpLog` 的 `finally` 需幂等清理 `PUMP_THREADS`）、`evaluateAsync`/`runCommand`/`runProcess` 的依赖：主路径在 `trim`/`saveArtifacts` 前调用严格版，`finally` 兜底调用宽松版。

**（D）测试与文档资产（问题 2、3、4）**
- `ProductionConfigValidatorTest#unknownEnvIsRejected`（输入 `production`/`prd`/随机串，断言抛错且消息含「不支持的 APP_ENV=」）。
- `RunnerLogPumpTest` 新增超时/仍存活分支用例（或对 `awaitPumpInternal` 直接断言返回 `false`）。
- README 新增「QA 数据清理」说明与「本轮遗留 QA 标识」。

## 1.2 存量功能详细分析

### 1.2.1 `verify-runner.ps1` 现状（问题 1）

- **接口契约（脚本行为）**：`powershell -ExecutionPolicy Bypass -File scripts/verify-runner.ps1`；启动前 `Test-Path $Jar` 与 jar 时效校验（71-87）失败即 `throw`；`try` 内设置环境变量、`Start-Process` 拉起 `java -jar`（106-108）、健康检查、并发/失败/证据断言；`finally` 清证据目录、恢复环境变量、打印清理提示。
- **业务规则现状**：`$proc = Start-Process ... -PassThru`（106-108），即脚本直接返回的进程通常就是 `java` 进程本身；但 Spring Boot 运行期会派生 `node`（预览服务、Playwright/浏览器截图）子进程。
- **缺陷根因**：
  1. `finally` 条件 `if ($null -ne $proc -and -not $proc.HasExited)`（201）：**父进程一旦已退出就跳过清理**，而实际监听 8084 的 Java 子进程或派生 node 进程可能仍存活。
  2. `Stop-Process -Id $proc.Id -Force`（202）：**只终止单个 PID，不递归子孙**，Spring Boot 派生的 node/浏览器子进程与可能的 java 子进程不被覆盖。
  3. **无启动前 8084 占用检查、无清理后端口释放确认**：端口冲突与残留仅靠人工观察，违背「验收可重复」。
  4. 输出仅 `Runner 验证实例已停止（pid=...）`（203，且仅在未退出时），**无法区分父 PID / 实际监听 Java PID / 端口状态**。
- **约束**：仅在 node/npm 可用时运行（否则 SKIPPED，11-15）；需本地 MySQL 与浏览器；jar 时效校验前置。

### 1.2.2 `ProductionConfigValidator` 现状（问题 2）

- **接口契约**：`static void validate(String env, String engineMode, String jwtSecret)`，违规则抛 `IllegalStateException`（消息中文）；`@PostConstruct check()`（29-32）注入 `skillproof.env`（默认 prod）、`skillproof.engine.mode`（默认 mock）、`skillproof.jwt.secret`（默认空）后调用。
- **业务规则现状**（37-56）：`production = normalizedEnv.isEmpty() || "prod".equalsIgnoreCase(...)`；**`if (!production) return;`**；prod 下校验 `engineMode==runner`、`jwtSecret` 非空/非默认/`trim().length()>=32`。
- **缺陷根因**：`if (!production) return;` 使**任何非空、非 `prod` 的取值（`production`、`prd`、任意拼写错误）都被无条件放行**，直接跳过 prod 校验并以 `mock` 启动——即「非法 `APP_ENV` 绕过生产校验」。
- **文档根因**：头注释（8-13）「本地/测试默认 APP_ENV=dev，仍可用 mock 演示」与 `application.yml:32`（默认 `prod`）矛盾，误导部署者。
- **约束**：fail-closed（失败即启动失败）；`DEFAULT_JWT_SECRET`、`MIN_JWT_SECRET_LENGTH=32` 为 `public static final`（供测试引用）；测试 classpath 固定 `dev+mock`。

### 1.2.3 `RunnerEvaluationEngine.awaitPump` / `pumpLog` 现状（问题 3）

- **接口契约**：
  - `static Process startProcess(...)`（384-402）：登记 `PUMP_THREADS.put(process, pump)` 后启动 daemon pump。
  - `static void pumpLog(Process, Path)`（405-434）：`try (InputStream in = process.getInputStream() ...)` 循环 `in.read(buffer)`，超 `LOG_BYTE_LIMIT` 丢弃并写一次完整截断提示，异常忽略。
  - `static void awaitPump(Process, long)`（440-457）：`PUMP_THREADS.remove(process)` 取线程 → `pump.join(timeoutMs)` → 若 `pump.isAlive()` 则 `log.warn + pump.interrupt()`。
  - 调用点：预览 server 主路径（144-145）、`finally` 兜底（187-188）、`runCommand`（249、253）、`runProcess`（360、364）。
- **缺陷根因**：
  1. pump 阻塞于 `in.read()`（418）；`pump.interrupt()`（452）**不能解除对底层管道流的阻塞读取**，线程可能继续 `isAlive()` 并继续写日志。
  2. 超时后**不关闭输入流、不再次有限等待、不向调用方报告失败**；`evaluateAsync` 随后仍执行 `trim(consoleLog)`（147）与 `saveArtifacts`（150），与仍写入的 pump **并发截断/写坏**，可能「日志不完整却 `complete` 成功」。
  3. `PUMP_THREADS.remove` 虽在 `awaitPump` 开头执行，但**异常路径无 `finally` 兜底 remove，也无对存活线程的最终 join**，存在映射清理不彻底与可测试性不足。
- **约束**：`PUMP_JOIN_TIMEOUT_MS=15s` 有界等待不得突破 `RUNNER_TIMEOUT_SECONDS=150s`；pump daemon；正常路径日志完整性与 1MB 上限不变。

### 1.2.4 `README`/注释现状（问题 4）

- **契约**：README 为验收依据之一，测试数量、日志上限、`APP_ENV` 默认值、超时行为须与实现一致，不得把未实现项写成已实现。
- **缺陷**：`README.md:239`「新增后端单元测试（`mvn -o test`，共 19 例）」与实测 62 矛盾；`README.md:280` 日志描述仅「有界等待」未体现「超时诚实失败」；`README.md:277` `APP_ENV` 默认 prod 描述正确但需与修正后的代码头注释一致；缺「本轮遗留 QA 数据（`taskId=19`、`submissionIds=45,46,47`）」与误删提示。

---
# 二、增量设计方案

> 本章给出四项问题的目标架构与接口契约，聚焦「怎么做」的设计决策，不含逐行实现。组织原则：先整体后局部、接口优先于数据模型、每个决策附选择理由。

## 2.1 实现模型

### 2.1.1 上下文视图

本轮不引入新进程中间件，均利用现有「验收脚本 → 后端 Java（监听 8084）→ 本地 MySQL + 证据目录 + Runner 子进程」与「操作系统进程/端口子系统」完成。

```plantuml
@startuml
actor "维护者 / QA" as QA
actor "部署 / 运维" as OPS
node "verify-runner.ps1" as VR
node "SkillProof 后端\njava -jar (监听 8084)" as BE
database "本地 MySQL" as DB
node "Runner 子进程\nnode/浏览器 (8084)" as RUN
node "操作系统\n进程/端口子系统" as OS

QA --> VR : 执行验收
VR --> OS : 端口占用检查 / 进程树清理 / 端口释放确认\n(每轮验收各 1 次 + 有界轮询)
VR --> BE : 启动 / 健康检查 / 提交评测 (HTTP, 秒级)
OPS --> BE : 设置 APP_ENV/ENGINE_MODE/JWT_SECRET (启动时 1 次)
BE --> DB : 持久化任务/提交/证据 (按需)
BE --> RUN : ProcessBuilder 启动 (按提交)
RUN --> OS : 监听 8084 (验收场景)
@enduml
```

- 上游调用方：维护者执行脚本；运维设置环境变量。下游依赖：MySQL、证据目录、Runner 子进程、OS 进程/端口能力。
- 通信协议：脚本↔后端 HTTP/JSON（`/api/*`）；脚本↔OS 为 PowerShell CIM/`taskkill`/`Get-NetTCPConnection`；后端↔子进程为 `ProcessBuilder` + stdout 管道。

### 2.1.2 服务/组件总体架构

```plantuml
@startuml
package "验收脚本 verify-runner.ps1" {
  [Test-PortFree / Get-ListeningPid] as PORT
  [Stop-ProcessTree] as TREE
  [Wait-PortReleased] as WAIT
  [Assert-RunnerSuccess] as ASSERT
}
package "后端 service" {
  [ProductionConfigValidator\n白名单门禁] as PCV
  [RunnerEvaluationEngine\nawaitPumpInternal / pumpLog] as REE
}
package "文档" {
  [README\n测试数/超时/QA 清理] as DOC
}
PORT --> TREE : 端口占用则拒绝启动\n(无占用才继续)
TREE --> WAIT : 清理后确认释放\n(每轮 1 次)
WAIT --> ASSERT : 释放成功才输出「已停止」
PCV : validate(env,engineMode,jwtSecret)\n空→prod / dev→放行 / 其它→抛错
REE : startProcess/pumpLog\nawaitPumpInternal(unblock) / awaitPump(严格)
VR --> PCV : 启动时环境变量决定分支\n(每次启动 1 次)
@enduml
```

- 模块职责：`ProductionConfigValidator` 启动门禁（问题 2）；`RunnerEvaluationEngine` 负责 pump 生命周期与诚实收尾（问题 3）；脚本四个函数负责端口/进程/释放/断言（问题 1）；`README` 负责一致性说明（问题 4）。
- 依赖方向：脚本函数串行（端口检查→清理→释放确认→断言输出）；脚本→后端启动校验；后端→子进程。均单向、无循环。
- 配置策略：kebab-case + 环境变量覆盖保持既有约定（如 `skillproof.env: ${APP_ENV:prod}`）；`APP_ENV` 白名单常量与 `JWT` 规则在代码内固化。

### 2.1.3 实现设计文档

**（A）问题 1：验收脚本进程生命周期（活动图）**

关键设计决策：**启动前只探测不杀；退出清理以「进程树整体」为单位；清理后以「端口是否释放」作为唯一客观成功判据；只终止本次进程树。**

```plantuml
@startuml
start
:检查 8084 端口 (Get-NetTCPConnection -State Listen);
if (8084 已被占用?) then (是)
  :输出中文错误(含端口号/占用PID);
  :非零退出(不启动后端、不杀既有进程);
  stop
endif
:启动 java -jar (记录 parentPid = $proc.Id);
:健康检查后记录 javaPid = 监听8084的 OwningProcess;
:执行并发/失败/证据断言;
:finally 进入清理阶段;
:Stop-ProcessTree(parentPid) —— taskkill /T /F 或 CIM 子孙遍历;
note right: 无论 HasExited 真假均执行\n仅作用于本次进程树
:Wait-PortReleased(8084, 10s) 有界轮询;
if (8084 仍被监听?) then (是)
  :输出端口占用错误;
  :打印 parentPid / javaPid / 端口仍占用;
  :非零退出(不打印"已停止");
  stop
endif
:打印 parentPid / javaPid / 端口已释放;
:输出 taskId / submissionIds / QA 清理提示;
:输出"已停止";
stop
@enduml
```

- 决策理由：仅靠「父进程 HasExited」判定不可靠（父可能先退、子孙残留），故以 **PID 进程树 + 端口监听** 双证；端口是「Runner 是否真停」的唯一客观依据，故以其释放作为成功判据。
- 误杀防护：`Stop-ProcessTree` 仅对 `parentPid` 及其后代操作；对「监听 8084 的 javaPid」额外校验其为本次进程树后代后才纳入清理，避免终止非本次 java/node。
- 分支策略：端口占用 → 非零退出且不杀；清理后释放 → 「已停止」+ 0；清理后仍占用 → 非零退出且不打印「已停止」。

**（B）问题 2：启动配置门禁（活动图）**

关键设计决策：**以白名单取代「非 prod 即放行」，未知值 fail-closed 并回显原值。**

```plantuml
@startuml
start
:读取 APP_ENV / ENGINE_MODE / JWT_SECRET;
if (APP_ENV 为空/未设置?) then (是)
  :production = true;
else if (APP_ENV == dev, 忽略大小写?) then (是)
  :放行(允许 mock);
  stop
else if (APP_ENV == prod, 忽略大小写?) then (是)
  :production = true;
else (白名单外/未知值)
  :抛出"不支持的 APP_ENV=<原始值>";
  stop
endif
if (production) then (是)
  if (ENGINE_MODE != runner?) then (是)
    :抛错 fail-closed(禁止 mock);
    stop
  endif
  if (JWT_SECRET 空/默认串/长度<32?) then (是)
    :抛错 fail-closed;
    stop
  endif
endif
:启动成功;
stop
@enduml
```

- 决策理由：`test` 环境中 `application.properties` 已固定 `skillproof.env=dev`，故白名单只需 `{prod, dev}`，**无需纳入 test**；未知值回显原始 `env`（而非归一化值），便于运维定位拼写错误。

**（C）问题 3：`awaitPump` 日志收尾（状态图）**

关键设计决策：**超时不是「忽略」，而是「先解除阻塞、再有界确认，无法收尾即让本次评测失败」，且 `trim`/`saveArtifacts` 只在收尾成功后执行。**

```plantuml
@startuml
[*] --> 等待收尾
等待收尾 --> 已收尾 : pump.join(timeout) 成功
等待收尾 --> 解除阻塞 : join 超时且仍存活
解除阻塞 --> 再等待 : closeProcessInputQuietly(process.getInputStream())
再等待 --> 已收尾 : 再次 join 内结束
再等待 --> 收尾失败 : 仍有界等待后仍存活
已收尾 --> 记录已清理 : finally PUMP_THREADS.remove(process)
记录已清理 --> [*] : 返回 true
收尾失败 --> 记录已清理2 : finally PUMP_THREADS.remove(process)
记录已清理2 --> [*] : 返回 false / 主路径抛 RunnerException
@enduml
```

- 决策理由：`interrupt()` 无法解除管道 `read()` 阻塞，唯一可靠手段是**关闭子进程输入流**使 `pumpLog` 的 `in.read` 抛异常退出；关闭后仍需再次 join 才能判定「真停止」。若仍失败，主路径（`runCommand`/`runProcess`/预览 server 主路径）抛 `RunnerException` → `evaluateAsync` 捕获 `markFailed`，**不进入 `saveArtifacts`**，杜绝「不完整日志冒充成功」。
- 边界区分：`finally` 兜底清理（进程已 kill）调用宽松版，仅记录告警、不掩盖主异常；主路径调用严格版，失败即评测失败。
- 映射清理：`awaitPump` 与 `pumpLog` 均在 `finally` 幂等 `PUMP_THREADS.remove(process)`，避免超时/异常路径残留。

## 2.2 接口设计

### 2.2.1 总体设计

- **对外 REST 接口**：本轮不新增、不删除、不改名、不改字段语义，保持向后兼容（细节见第三章）。
- **内部契约**：
  - `ProductionConfigValidator.validate(...)` 签名不变（被测试依赖），行为收紧为白名单。
  - `RunnerEvaluationEngine.awaitPump(Process, long)` 保持 `static void` 签名（现有测试以 void 调用兼容），仅在失败时抛 `RunnerException`；新增 `static boolean awaitPumpInternal(Process, long, Consumer<Process>)` 作为可测试内核。
  - 脚本内部函数为脚本本地契约，不对外。
- 稳定性等级：

| 接口/方法 | 类别 | 稳定性 | 说明 |
| --- | --- | --- | --- |
| `ProductionConfigValidator.validate(env,engineMode,jwtSecret)` | 内部静态 | 稳定（签名不变、行为收紧） | 白名单门禁，未知值/违规抛 `IllegalStateException` |
| `RunnerEvaluationEngine.awaitPump(process,timeoutMs)` | 内部静态 | 稳定（签名不变、新增失败语义） | 主路径严格版；收尾失败抛 `RunnerException` |
| `RunnerEvaluationEngine.awaitPumpInternal(process,timeoutMs,unblock)` | 内部静态（新增） | 实验 | 可测试内核，返回是否已收尾 |
| `verify-runner.ps1` 输出字段 | 脚本输出 | 稳定（新增只增） | 新增 parentPid/javaPid/portReleased |
| `GET /api/submissions/{id}` 等 REST | REST | 稳定 | 不涉及本轮改动 |

### 2.2.2 接口清单

**（1）`ProductionConfigValidator.validate(String env, String engineMode, String jwtSecret)`**
- 签名：`static void validate(String env, String engineMode, String jwtSecret)`。
- 业务说明：启动期环境配置门禁，采用白名单 `{prod, dev}`。
- 前置条件：由 `@PostConstruct check()` 注入 `skillproof.env/engine.mode/jwt.secret` 调用。
- 后置条件：`dev` 直接放行（允许 mock）；`prod`/空值进入 prod 校验；通过则启动继续。
- 异常映射：未知值 → `IllegalStateException("不支持的 APP_ENV=<原始值>")`；prod 下非 runner → 「禁止使用 Mock 评测引擎」；密钥空/默认/短于 32 → 中文拒绝消息。

**（2）`RunnerEvaluationEngine.awaitPump(Process process, long timeoutMs)`（严格版）**
- 签名：`static void awaitPump(Process process, long timeoutMs)`。
- 业务说明：等待指定进程的 pump 线程收尾，保证后续 `trim`/`saveArtifacts` 不再与写入并发。
- 前置条件：`process` 由 `startProcess` 登记；`timeoutMs` 有界（默认 `PUMP_JOIN_TIMEOUT_MS=15s`）。
- 后置条件：成功 → pump 已结束、`PUMP_THREADS` 已清理；失败 → 抛 `RunnerException("Runner 日志线程无法收尾：...")`，由调用方转 `markFailed`。
- 异常映射：`InterruptedException` → 恢复中断标志；收尾失败 → `RunnerException`（中文）。

**（3）`RunnerEvaluationEngine.awaitPumpInternal(Process process, long timeoutMs, Consumer<Process> unblock)`（可测试内核）**
- 签名：`static boolean awaitPumpInternal(Process process, long timeoutMs, java.util.function.Consumer<Process> unblock)`。
- 业务说明：抽取的收尾内核；`unblock` 为「解除阻塞」动作（主路径注入关闭输入流）。
- 后置条件：返回 `!pump.isAlive()`；`finally` 中 `PUMP_THREADS.remove(process)`。
- 测试契约：注入空 `unblock`（不解除）即可稳定复现「仍存活 → 返回 false」分支，不依赖偶然时序。

**（4）`verify-runner.ps1` 脚本输出契约**
- 入口：`powershell -ExecutionPolicy Bypass -File scripts/verify-runner.ps1`。
- 新增输出字段：`parentPid=<启动进程PID>`、`javaPid=<监听8084的OwningProcess>`、`portReleased=<true/false>`、`taskId=...`、`submissionIds=...`、QA 清理提示。
- 前置条件：8084 空闲、Local MySQL/node/npm/浏览器可用、jar 已打包且新于源码。
- 后置条件：进程树被清理、8084 已释放；失败时非零退出且不打印「已停止」；恢复环境变量。

## 2.3 数据模型

### 2.3.1 设计目标

- **无表结构变更**：本轮不新增表、不改字段、无 DDL 迁移，复用既有 `submissions/score_items/evidence_artifacts`。
- 需支持：脚本运行期「进程会话」状态（父 PID / Java PID / 端口状态）仅存在于内存，用于清理与输出。
- 兼容性：`APP_ENV` 白名单为「收紧安全语义」，不改变持久化含义；既有 QA 数据（`taskId=19`、`submissionIds=45,46,47`）保持原样，仅文档留痕。

### 2.3.2 模型实现

本轮无新增持久化领域对象；以下为**运行期概念模型**（脚本会话与配置判定），非数据库实体，故不含 `id`/`create_time` 等技术字段：

```plantuml
@startuml
class ProcessSession {
  parentPid : int
  javaPid : int?
  port : int
  portReleased : bool
}
class AppEnvProfile {
  name : String
  requiresRunner : bool
  requiresStrongJwt : bool
  allowsMock : bool
}
class PumpHandle {
  process : Process
  thread : Thread
  settled : bool
}
AppEnvProfile "1" --> "1" ProcessSession : 启动门禁通过后创建
ProcessSession "1" o-- "0..*" PumpHandle : 派生 Runner 子进程
note right of AppEnvProfile : prod/空→requiresRunner+StrongJwt;\ndev→allowsMock;\n其它→非法(抛错)
note right of PumpHandle : 收尾成功 settled=true\n否则本次评测失败
@enduml
```

- 对象关系：一次验收对应一个 `ProcessSession`；其后端可派生多个 `PumpHandle`（npm/预览/截图）。
- 生命周期：`ProcessSession` 随脚本退出销毁；`PumpHandle` 在 `awaitPump` 收尾后置 `settled` 并从 `PUMP_THREADS` 移除。
- 持久化策略：无变化（沿用 JPA `ddl-auto: update`），本轮无需重新设计表。

---
# 三、接口与兼容性说明

## 3.1 兼容性总则

1. **不改无关 API**：本轮不新增/删除/改名任何对外 REST 接口，`GET /api/submissions/{id}`、`/api/health`、`/api/tasks/**` 等契约保持不变。
2. **接口字段只增不删**：脚本输出新增 `parentPid/javaPid/portReleased` 为**只增**字段；REST 字段零改动。
3. **不回退已有修复与测试**：第一轮 P0-1（分数显示防御）、P0-2（日志 pump）、P1-1（APP_ENV 默认 prod）、P1-2（脚本加固）、P2-1（文档一致性）的代码与测试全部保留。
4. **不删除测试、不降低断言**：仅新增用例与断言，不影响既有断言强度。
5. **不重写既有逻辑**：Mock 标识、AI 状态门禁、Rubric 历史快照、自定义 rubric 编辑器、JWT 吊销逻辑均保持不变。

## 3.2 变更影响与兼容策略

| 变更项 | 变更性质 | 兼容策略 |
| --- | --- | --- |
| `APP_ENV` 白名单 `{prod, dev}` | 行为收紧：`production`/`prd`/未知值由「放行」改为「拒绝启动」 | 属有意安全收紧；运维改用合法值（`dev` 本地 / `prod` 生产）；README 明确 |
| `awaitPump` 收尾失败 | 行为收紧：收尾失败由「告警后继续」改为「本次评测失败」 | 正常路径不变；仅异常路径收紧；`static void` 签名不变，现有测试调用兼容 |
| `awaitPumpInternal` | 新增内部方法 | 纯新增，不影响既有调用方 |
| `verify-runner.ps1` 输出 | 新增进程/端口字段 | 只增不删，既有 taskId/submissionIds/清理提示保留 |
| `README`/代码注释 | 文档修正 | 与实现对齐，无代码行为影响 |
| 数据表结构 | 无变更 | 无 DDL、无数据迁移 |

结论：**对外接口零破坏性变更、无数据迁移**；仅 `APP_ENV` 白名单与 `awaitPump` 异常路径为有意的安全/诚信收紧。

---

# 四、测试策略与验证步骤

## 4.1 新增/修改测试清单

| 测试文件 | 用例 | 关键断言 | 依赖 |
| --- | --- | --- | --- |
| `ProductionConfigValidatorTest`（新增） | `unknownEnvIsRejected` | `validate("production", ...)`、`validate("prd", ...)`、随机串均抛 `IllegalStateException`，且消息含「不支持的 APP_ENV=」（回显原始值） | 无 |
| `ProductionConfigValidatorTest`（保留） | `prodMockIsRejected` / `prodRunnerWithCustomSecretIsAllowed` / `prodShortJwtSecretIsRejected` / `blankEnvFailsClosedAsProd` / `devMockIsAllowed` | prod+mock 拒绝、prod+runner+强密钥 32 通过、31/短密钥拒绝、空值+mock 拒绝、dev+mock 允许 | 无 |
| `RunnerLogPumpTest`（新增） | 超时/仍存活分支 | 对 `awaitPumpInternal(process, 短超时, 空unblock)` 返回值断言：`false`（仍存活即失败语义）；或严格 `awaitPump` 抛 `RunnerException` | 需要可控进程/线程；无 node 时用受控 `Thread` 或按 assume 跳过，不伪造 |
| `RunnerLogPumpTest`（保留，不削弱） | `pumpWaitsSoTailIsComplete` / `pumpTruncatesBeyondLimitWithCompleteNotice` | 正常路径尾部完整、1MB 上限、截断提示完整；两用例断言原样保留 | 需要 node；缺失按 assume 跳过 |
| `verify-runner.ps1`（端到端） | 脚本行为断言 | 端口占用非零退出且不杀既有、进程树清理后 8084 释放、无残留 `java.exe -jar skillproof-backend.jar`、输出 parentPid/javaPid/portReleased | 本地 MySQL/node/npm/浏览器 |

> 断言原则：新增用例不得依赖偶然时序（超时分支通过注入空 `unblock` 稳定复现）；不降低既有断言；不删除任何测试。

## 4.2 验证步骤（必须实际执行，禁止伪造）

| 序号 | 命令 | 预期结果 |
| --- | --- | --- |
| 1 | `cd backend; mvn -o -q test` | 全部通过：0 failure、0 error、0 skipped（Node 缺失时 pump 用例按 assume 跳过须如实说明）；记录实际测试数（基线 62 + 本轮新增），并回填 README |
| 2 | `cd frontend; npm run build` | 构建成功、无编译错误 |
| 3 | `cd backend; mvn -o -q -DskipTests package` | 生成 `target/skillproof-backend.jar`，其 `LastWriteTime` 晚于本轮所有源码/脚本修改时间 |
| 4 | `powershell -ExecutionPolicy Bypass -File scripts/verify-runner.ps1` | health `engineMode=runner`/`runnerEnabled=true`；并发两笔 SCORED；readme 满分且 `autoScoredCount≥1`；证据 ≥6；fixture 不存在 FAILED 且含「示例项目不存在」；输出 parentPid/javaPid/portReleased/taskId/submissionIds 与清理提示 |
| 5 | 脚本结束后端口/进程检查 | `Get-NetTCPConnection -LocalPort 8084 -State Listen` 为空；`Get-Process java` 中无 `skillproof-backend.jar` 残留 |
| 6 | 端口占用场景：先占用 8084 再运行脚本 | 脚本非零退出、打印端口占用错误、**未终止既有占用进程** |
| 7 | 非法 APP_ENV 验证：`production`/`prd`/任意未知值启动 | 启动失败，日志含「不支持的 APP_ENV=<值>」；`dev+mock` 正常启动；未设 `APP_ENV`+`mock` 启动失败；`prod+runner+强密钥` 成功 |

补充说明：
- 第 5 步的「无残留 java 进程」检查建议以命令行过滤：`Get-CimInstance Win32_Process -Filter "Name='java.exe'" | Where-Object { $_.CommandLine -like '*skillproof-backend.jar*' }` 结果为空。
- jar 时效以 `Get-Item target/skillproof-backend.jar | Select LastWriteTime` 与 `backend/src/main`、`pom.xml` 最新修改时间比对。
- 若本地 MySQL/浏览器缺失导致第 4 步无法执行，须如实标注「环境不具备」，不得伪造通过。

---

# 五、风险与回滚点

| 风险 | 影响 | 缓解 | 回滚点 |
| --- | --- | --- | --- |
| 清理后 8084 未及时释放导致脚本失败 | 验收前置/退出报错 | `Wait-PortReleased` 设有界窗口（≤10s）；`taskkill /T /F` 强杀整树；失败明确报错不误报成功 | 调整等待窗口或排查占用源 |
| `Stop-ProcessTree` 误杀无关进程 | 影响其他 java/node | 仅作用于本次 `parentPid` 进程树；对 8084 监听 PID 校验为本次后代才清理 | 收紧为仅按 PID 树；人工复核命令行 |
| `awaitPump` 失败使评测失败率上升 | 极端慢 IO 下提交失败 | 15s 有界 + 关闭输入流解除阻塞；仅异常路径收紧 | 调高 `PUMP_JOIN_TIMEOUT_MS`（常量）后重打包 |
| 白名单收紧导致旧环境（`production`/`prd`）启动失败 | 部署中断 | 属预期安全收紧；README/异常消息明确合法值；测试固定 `dev` | 运维改用 `dev`/`prod` 合法值 |
| README 测试数随新增用例变化 | 文档与实测不一致 | 第 1 步后以实测回填 | 按实测数字更新 README |
| QA 数据残留 | DB 记录堆积 | 脚本输出 taskId/submissionIds；README 记录本轮 `taskId=19`、`submissionIds=45,46,47` 与定向清理方法 | 按标识人工清理，勿误删原业务数据 |

总体回滚策略：本轮改动均为**源码/脚本/文档类，无 DDL、无数据迁移**，通过 Git 回退对应文件即可；回滚后重打包顺序为 `mvn -o -q -DskipTests package` → 重新启动。所有范围外项（云部署、Docker 沙箱、真实 SSIM/Playwright/ESLint/Lighthouse 等）保持「未实现」标注，不纳入本轮验收。

---