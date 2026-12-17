# SkillProof 五大收尾修复 · 技术设计文档（design.md）

> 本文档为第二阶段「实现方案创建」产出，基于已确认的需求规格，并经**实际读取存量源码**完成现状分析。
> 范围：P0-1 前端分数显示防御、P0-2 Runner 日志 pump 线程同步、P1-1 APP_ENV 默认值 fail-closed、P1-2 验收脚本加固、P2-1 文档与代码一致性。
> 不在本轮范围：云部署、OBS/Redis/CodeArts 对接、Linux/ECS 截图路径适配、Docker/低权限沙箱、真实 SSIM/Playwright/ESLint/Lighthouse/axe 自动评分。

---

## 现状核对结论

经逐文件读取源码并比对需求，**五项需求在当前存量代码中均已落地，并配有对应单元测试**。README 中已记录「62 个测试全部通过」、日志上限统一说明与「本轮未实现」清单。因此本文档的定位是：**以现状实现为设计基线的「实现方案 + 兼容性 + 测试 + 验证 + 风险回滚」说明**，用于验收、复核与回归，而非重新设计。

| 需求编号 | 落地文件 | 关联测试 | 结论 |
| --- | --- | --- | --- |
| P0-1 | `frontend/src/views/SubmissionDetailView.vue` | 前端构建 + 人工验收用例 | 已实现 |
| P0-2 | `backend/src/main/java/com/skillproof/service/RunnerEvaluationEngine.java` | `RunnerLogPumpTest`、`RunnerProcessTreeTest` | 已实现 |
| P1-1 | `application.yml`、`ProductionConfigValidator.java`、`application.properties(test)` | `ProductionConfigValidatorTest` | 已实现 |
| P1-2 | `scripts/verify-runner.ps1` | 脚本自身断言（端到端） | 已实现 |
| P2-1 | `README.md` | — | 已实现 |

---

# 一、需求与存量功能关系分析

## 1.1 需求功能与存量功能对比

### 1.1.1 已实现功能

| 需求功能 | 存量功能 | 代码位置 | 匹配度 |
| --- | --- | --- | --- |
| P0-1 finalScore 非空优先显示教师终评（含真实 0 分） | `hasDisplayScore`/`displayScore` 先判 `finalScore != null` | `frontend/src/views/SubmissionDetailView.vue:41-51` | 100% |
| P0-1 无终评时按 `scoreAvailable && totalScore != null` 显示 AI 初评 | `displayScore` 第二分支判断 | `SubmissionDetailView.vue:46-51` | 100% |
| P0-1 其余情况不渲染 ScoreRing，显示「—/待人工评分」 | 模板 `v-if="hasDisplayScore"` 否则 `score-ring-empty` 显示「—」+「待人工评分」 | `SubmissionDetailView.vue:286-292` | 100% |
| P0-1 displayScore 禁止以 0 作为未知值回退 | `displayScore` 未命中时 `return null`（不返回 0） | `SubmissionDetailView.vue:46-51` | 100% |
| P0-2 统一日志上限常量 | `LOG_BYTE_LIMIT = 1_048_576L`（1MB），`pumpLog` 与 `trim` 共用 | `RunnerEvaluationEngine.java:50-51,405-434,792-797` | 100% |
| P0-2 pump 线程与 Process 关联 | `PUMP_THREADS`（`ConcurrentHashMap<Process,Thread>`）登记与移除 | `RunnerEvaluationEngine.java:54-55,397-400,444` | 100% |
| P0-2 runProcess/runCommand 结束前有界等待 pump | `awaitPump(process, PUMP_JOIN_TIMEOUT_MS)`（15s 有界，超时中断并告警） | `RunnerEvaluationEngine.java:52-53,249,253,360,364,440-457` | 100% |
| P0-2 预览 server kill 后先等日志线程再 trim/saveArtifacts | `killProcessTree(server) → awaitPump(server) → trim(consoleLog) → saveArtifacts` | `RunnerEvaluationEngine.java:143-150` | 100% |
| P0-2 可重复测试：接近/超过上限退出后尾部完整且不并发截断 | `RunnerLogPumpTest`（两用例：接近上限不截断、超限写完整截断提示） | `backend/src/test/java/com/skillproof/service/RunnerLogPumpTest.java:24-85` | 100% |
| P1-1 APP_ENV 默认 prod（未设置即 fail-closed） | `skillproof.env: ${APP_ENV:prod}`；校验对空/null 按 prod 处理 | `application.yml:32`；`ProductionConfigValidator.java:38-43` | 100% |
| P1-1 生产必须 ENGINE_MODE=runner | 非 runner 抛 `IllegalStateException` | `ProductionConfigValidator.java:44-47` | 100% |
| P1-1 JWT 拒绝空值/内置默认串/短于 32 字符 | 空/默认串拒绝 + `MIN_JWT_SECRET_LENGTH=32` 长度校验 | `ProductionConfigValidator.java:17-18,35,48-55` | 100% |
| P1-1 本地/测试显式 dev，补测试配置 | test classpath `skillproof.env=dev`、`engine.mode=mock` | `backend/src/test/resources/application.properties:3-4` | 100% |
| P1-1 补测试（fail-closed / 短密钥边界） | 6 个用例含空 env、短密钥 31/32 边界 | `ProductionConfigValidatorTest.java:10-61` | 100% |
| P1-2 jar 存在且晚于 src/main 与 pom.xml | jar 时效校验，过期抛错并提示重新打包 | `scripts/verify-runner.ps1:71-87` | 100% |
| P1-2 显式设置 APP_ENV 并在 finally 恢复 | `$env:APP_ENV="dev"`；finally 恢复旧值/删除 | `verify-runner.ps1:102-105,215-217` | 100% |
| P1-2 保留并发成功、README 自动分、fixture 不存在 FAILED、证据数量检查 | `Assert-RunnerSuccess`（readme 满分、并发 2 提交、证据 ≥6）等 | `verify-runner.ps1:127-198` | 100% |
| P1-2 结束输出 taskId/submissionId 与清理提示 | finally 输出 `QA 清理提示：taskId=... submissionIds=...` | `verify-runner.ps1:219-222` | 100% |
| P2-1 README 测试数量更新（62） | README 记录 62 个测试全部通过 | `README.md:249,284` | 100% |
| P2-1 README 日志上限说明与代码一致 | README 说明 `LOG_BYTE_LIMIT = 1MB`，明确不存在 2MB/1MB 不一致 | `README.md:280` | 100% |
| P2-1 README 明确记录本轮未实现项 | 「本轮明确未实现（不得视为已完成）」清单 | `README.md:272,286-287` | 100% |

### 1.1.2 需要扩展的功能

经核对，本轮**无强制扩展项**：五项需求均以对存量代码的定向改造/新增测试/文档更新方式完成，未改变对外契约。以下为可选的后续增强（不属于本轮验收范围，仅作设计留痕）：

| 可选增强 | 现状约束 | 扩展方向 |
| --- | --- | --- |
| pump join 超时值可配置 | 现为常量 `PUMP_JOIN_TIMEOUT_MS=15s` | 若未来 Runner 超时分级，可抽为 `skillproof.runner.pump-join-timeout-ms` 配置项 |
| 日志上限可配置 | 现为常量 1MB | 如需按任务级调整，可抽为配置项并保持默认 1MB |

> 说明：以上均为「可选」，本轮不实施，避免扩大改动面。

### 1.1.3 需要新增的功能或接口

- **对外 REST API**：无新增、无删除、无字段改名（保持接口字段兼容）。
- **数据表结构**：无新增表、无字段增删。
- **内部测试资产（新增）**：
  - `RunnerLogPumpTest`（P0-2 可重复测试，已存在）——输入：临时 Node 脚本输出接近/超过 1MB；输出：断言 `build.log` 尾部标记完整、join 后文件大小稳定、超限写完整截断提示。
  - `ProductionConfigValidatorTest`（P1-1，已存在）——输入：`env/engineMode/jwtSecret` 组合；输出：允许/抛 `IllegalStateException` 的断言。
  - 关联既有测试：`RunnerProcessTreeTest`（进程树终止）、`RunnerCodeDetailsTest`。

## 1.2 存量功能详细分析

### 1.2.1 ProductionConfigValidator（P1-1）

- **接口契约**：静态方法 `validate(String env, String engineMode, String jwtSecret)`，无返回值，违规则抛 `IllegalStateException`（异常消息为中文）。`@PostConstruct check()` 在应用启动时以注入值调用。
- **业务规则**：
  1. `env` 为 null/空白 或 等于 `prod`（忽略大小写）→ 视为生产；其余值（如 `dev`）→ 直接放行（不再校验）。
  2. 生产下 `engineMode` 必须为 `runner`，否则拒绝。
  3. 生产下 `jwtSecret` 为空/空白/等于内置默认串 → 拒绝。
  4. 生产下 `jwtSecret.trim().length() < 32` → 拒绝。
- **扩展点**：`DEFAULT_JWT_SECRET`、`MIN_JWT_SECRET_LENGTH` 为 `public static final`，供测试与被调用方引用。
- **约束**：校验在 `@PostConstruct` 阶段执行，失败即启动失败（fail-closed），不允许静默降级。

### 1.2.2 RunnerEvaluationEngine 日志 pump 机制（P0-2）

- **接口契约**：
  - `static Process startProcess(List<String> command, Path dir, Path logFile, String stage)`：启动进程并登记 pump 线程到 `PUMP_THREADS`，返回 `Process`。
  - `static void pumpLog(Process process, Path logFile)`：实时读取子进程输出写日志，超过 `LOG_BYTE_LIMIT` 丢弃并写一次截断提示（仍持续读取避免子进程阻塞）。
  - `static void awaitPump(Process process, long timeoutMs)`：从 `PUMP_THREADS` 取出线程并 `join(timeoutMs)`，超时则告警并 `interrupt`，**保证有界不无限阻塞**。
  - `static void killProcessTree(Process process)`：先终止后代再终止父进程，限时 `waitFor(5s)`。
  - `private void trim(Path logFile)`：按 `LOG_BYTE_LIMIT` 截断到上限。
- **业务规则/调用时序**：`runCommand`/`runProcess` 在 `waitFor` 后（正常或超时 kill 后）均调用 `awaitPump`；`evaluateAsync` 中预览 server 在 `killProcessTree` 后 `awaitPump` 再 `trim(consoleLog)` 与 `saveArtifacts`。
- **约束**：
  - join 超时不得突破既有 Runner 总超时机制（`timeoutSeconds`），故采用独立的 15s 有界等待。
  - pump 线程为 daemon，避免阻塞 JVM 退出。
  - 日志上限常量唯一，杜绝「写 1MB、裁 2MB」类不一致。

### 1.2.3 SubmissionDetailView 分数展示口径（P0-1）

- **接口契约（computed）**：
  - `hasDisplayScore`：`detail` 为空 → false；`finalScore != null` → true；否则 `scoreAvailable && totalScore != null`。
  - `displayScore`：命中上述任一有效分支返回对应分数，否则返回 `null`（**不返回 0**）。
  - `scoreDiff`：仅在 `scoreAvailable && finalScore!=null && totalScore!=null` 时计算，否则 `null`。
- **展示规则**：`ScoreRing` 仅 `v-if="hasDisplayScore"` 渲染；否则显示「—」+「待人工评分」；副标题按 `finalScore!=null ? '教师终评' : (scoreAvailable ? 'AI 初评' : '待人工评分')`。
- **约束**：验收用例「finalScore=null、scoreAvailable=false、totalScore=0 → 显示—/待人工评分，不能显示 0」由 `displayScore` 返回 `null` 保证。

### 1.2.4 verify-runner.ps1（P1-2）

- **接口契约（脚本行为）**：启动前校验 jar 存在且 `LastWriteTime` 晚于 `backend/src/main` 与 `pom.xml` 最新修改时间，不满足即 `throw` 并提示 `mvn -o -q -DskipTests package`。
- **业务规则**：`try` 内显式设 `APP_ENV=dev`、`ENGINE_MODE=runner`、`SERVER_PORT=8084`；`finally` 恢复/删除原值；保留并发成功、README 自动满分、fixture 不存在 FAILED、证据 ≥6 与文件名清单校验；结束输出 taskId/submissionId 与 QA 清理提示。
- **约束**：脚本不删除数据库记录（无删除 API），仅清理本地证据目录并明确提示人工清理。

### 1.2.5 README 文档一致性（P2-1）

- **契约**：测试数量（62）、日志上限（1MB 单常量）、未实现项清单需与代码一致；不得把未完成项写成「已实现」。
- **约束**：文档为验收依据之一，需随代码变更同步。
---

# 二、增量设计方案

> 本章以「目标设计（即当前存量实现）」表述五项的架构与接口设计，作为验收基线与后续回归的参照。设计聚焦架构与接口契约，不含逐行实现。

## 2.1 实现模型

### 2.1.1 上下文视图

本轮修复不引入新进程/新中间件，均在现有「Vue3 SPA → Spring Boot 后端 → MySQL + 本地证据文件系统 + 子进程 Runner」结构内完成。

```plantuml
@startuml
node "浏览器 (Vue3 SPA)" as SPA
node "Spring Boot 后端 (8081)" as BE
database "MySQL" as DB
folder "本地证据目录\n./data/evidence" as FS
node "Runner 子进程\nnpm / node / 浏览器" as RUN
node "验收脚本人侧\nverify-runner.ps1" as QA

SPA --> BE : HTTPS/JSON + Bearer JWT\n(提交详情轮询 /api/submissions/{id})
BE --> DB : JPA 持久化
BE --> FS : 读取/写入 build.log、console.log、截图
BE --> RUN : ProcessBuilder 启动\n(pump 读取 stdout)
QA --> BE : HTTP(/api)\n启动/校验/清理
@enduml
```

- 上游调用方：浏览器 SPA（提交详情页展示分数，依赖 P0-1 口径）；验收脚本（依赖 P1-2 启动校验）。
- 下游依赖方：MySQL（状态/分数/证据元数据）、本地证据目录（日志与截图）、Runner 子进程（构建/预览/截图）。
- 通信协议：SPA↔后端 HTTP/JSON；后端↔子进程为进程内 `ProcessBuilder` + `stdout` 管道（pump 线程读取）。

### 2.1.2 服务/组件总体架构

```plantuml
@startuml
package "后端 (service)" {
  [ProductionConfigValidator] as PCV
  [RunnerEvaluationEngine] as REE
  [EvaluationPersistenceService] as EPS
  [EvidenceStorage] as ES
}
package "前端 (views)" {
  [SubmissionDetailView\nhasDisplayScore/displayScore] as SDV
}
package "脚本" {
  [verify-runner.ps1\njar时效校验/环境隔离] as VR
}
[PCV] : validate(env,engineMode,jwtSecret)\n@PostConstruct fail-closed
[REE] : startProcess/pumpLog/awaitPump\nkillProcessTree/trim/saveArtifacts
VR --> PCV : 启动时 APP_ENV/ENGINE_MODE 决定校验分支
REE --> EPS : complete/markFailed
REE --> ES : saveArtifact(build.log/console.log/截图)
SDV ..> REE : 消费 /api/submissions/{id}\n(finalScore/totalScore/scoreAvailable)
@enduml
```

- 模块职责：
  - `ProductionConfigValidator`：启动期配置门禁（P1-1），fail-closed。
  - `RunnerEvaluationEngine`：真实评测执行与日志/证据采集（P0-2），负责 pump 生命周期管理。
  - `SubmissionDetailView`：分数展示口径（P0-1），仅消费后端返回字段，前端不做业务推断。
  - `verify-runner.ps1`：端到端验收与环境隔离（P1-2）。
- 依赖方向：脚本 → 后端启动校验；Runner → 持久化/存储；前端 → 后端 API。均单向依赖，无循环。
- 配置项策略：kebab-case + 环境变量覆盖，如 `skillproof.env: ${APP_ENV:prod}`、`skillproof.engine.mode: ${ENGINE_MODE:mock}`。

### 2.1.3 实现设计

**（A）日志 pump 生命周期（P0-2）**：进程启动即挂 pump；进程结束（正常/超时 kill）后必须先 `awaitPump` 再 `trim`/读取/落证据。

```plantuml
@startuml
start
:startProcess(command, logFile);
:创建 pump 线程 -> pumpLog(读 stdout 写 log, 超 1MB 截断);
:PUMP_THREADS.put(process, pump);
:process.waitFor(timeout);
if (进程在超时内结束?) then (是)
else (否)
  :killProcessTree(process);
endif
:awaitPump(process, 15s) 有界等待 pump join;
if (pump 仍存活?) then (是)
  :log.warn + pump.interrupt();
else (否)
endif
:trim(logFile) 按 LOG_BYTE_LIMIT 截断;
:读取/落证据 (saveArtifacts);
stop
@enduml
```

- 触发条件：子进程退出或超时；处理策略：始终 `awaitPump` 有界等待，超时告警中断而非无限阻塞。
- 预览 server 特例：`killProcessTree(server)` → `awaitPump` → `trim(consoleLog)` → `saveArtifacts`，确保 `console.log` 尾部完整、避免与写入并发截断。

**（B）分数展示决策（P0-1）**：

```plantuml
@startuml
start
if (detail 存在?) then (否)
  :hasDisplayScore=false;
  stop
endif
if (finalScore != null?) then (是)
  :显示教师终评 (含真实 0 分);
  stop
endif
if (scoreAvailable && totalScore != null?) then (是)
  :显示 AI 初评;
  stop
endif
:不渲染 ScoreRing\n显示「—/待人工评分」\ndisplayScore=null (不回退 0);
stop
@enduml
```

**（C）启动配置门禁（P1-1）**：

```plantuml
@startuml
start
:读取 env (默认 prod), engineMode, jwtSecret;
if (env 空白 或 == prod?) then (否 dev/其他)
  :放行 (允许 mock);
  stop
endif
if (engineMode == runner?) then (否)
  :抛异常 fail-closed (禁止 mock);
  stop
endif
if (jwtSecret 空/默认串?) then (是)
  :抛异常 fail-closed;
  stop
endif
if (jwtSecret 长度 < 32?) then (是)
  :抛异常 fail-closed;
  stop
endif
:启动成功;
stop
@enduml
```

## 2.2 接口设计

### 2.2.1 总体设计

- **对外 REST 接口**：本轮不新增、不删除、不改名、不改字段语义，保持向后兼容。前端仅消费 `/api/submissions/{id}` 已返回的 `finalScore`、`totalScore`、`aiTotalScore`、`scoreAvailable`、`autoScoredCount`、`manualRequiredCount`、`scoreItems[].evaluationStatus` 等现有字段。
- **内部方法契约**：以 `package-private static` 暴露 `startProcess/pumpLog/awaitPump/killProcessTree` 供测试复用（利于可重复测试），`trim/validate` 保持内部/静态。
- **接口稳定性等级**：
  - REST 现有字段：**稳定**（只增不减）。
  - `ProductionConfigValidator.validate` 签名：**稳定**（被测试依赖）。
  - `RunnerEvaluationEngine` 静态方法：**实验/内部**（仅供同包测试复用，非对外契约）。

| 接口/方法 | 类别 | 稳定性 | 说明 |
| --- | --- | --- | --- |
| `GET /api/submissions/{id}` | REST | 稳定 | 返回分数与证据计数，前端据此决定展示口径 |
| `ProductionConfigValidator.validate(env,engineMode,jwtSecret)` | 内部静态 | 稳定 | 启动门禁，违规抛 `IllegalStateException` |
| `RunnerEvaluationEngine.startProcess(command,dir,logFile,stage)` | 内部静态 | 实验 | 启动进程并登记 pump |
| `RunnerEvaluationEngine.pumpLog(process,logFile)` | 内部静态 | 实验 | 实时写日志，超限截断 |
| `RunnerEvaluationEngine.awaitPump(process,timeoutMs)` | 内部静态 | 实验 | 有界等待 pump 结束 |
| `RunnerEvaluationEngine.killProcessTree(process)` | 内部静态 | 实验 | 递归终止进程树 |
| `verify-runner.ps1` 参数（环境变量 `APP_ENV/ENGINE_MODE/SERVER_PORT`） | 脚本 | 稳定 | 显式隔离环境，finally 恢复 |

### 2.2.2 接口清单

**（1）`GET /api/submissions/{id}`（消费方：SubmissionDetailView）**
- 签名：`GET /api/submissions/{id}` → `200` 提交详情 JSON。
- 业务说明：提交详情与轮询；前端仅按字段判断展示。
- 前置条件：持有有效 JWT；学生仅可看本人，教师按归属范围。
- 后置条件：无副作用（只读）。
- 关键字段契约：`finalScore`（可为 null，非 null 即终评有效，含 0）、`totalScore`（AI 初评，可为 null）、`scoreAvailable`（布尔）、`aiTotalScore`、`autoScoredCount`、`manualRequiredCount`、`scoreItems[].evaluationStatus ∈ {AUTO_EVALUATED, MANUAL_REQUIRED}`。
- 异常映射：401 未认证 / 403 越权（前端跳 /403）/ 404 不存在。

**（2）`ProductionConfigValidator.validate(String env, String engineMode, String jwtSecret)`**
- 签名：`static void validate(String env, String engineMode, String jwtSecret)`。
- 业务说明：生产配置门禁；空 env 视为 prod（fail-closed）。
- 前置条件：`@PostConstruct` 注入 `skillproof.env`、`skillproof.engine.mode`、`skillproof.jwt.secret`。
- 后置条件：通过则启动继续；失败抛 `IllegalStateException` 导致启动失败。
- 异常映射：`engineMode!=runner` / `jwtSecret` 空或默认 / 长度<32 → `IllegalStateException`（中文消息）。

**（3）`RunnerEvaluationEngine.startProcess / pumpLog / awaitPump / killProcessTree`**
- 签名见上表。
- 业务说明：子进程与日志采集的可测试内部契约。
- 前置条件：`startProcess` 需有效命令与可写日志目录。
- 后置条件：`startProcess` 返回已挂 pump 的 Process；`awaitPump` 后日志线程已结束或已中断告警；`killProcessTree` 后进程树被终止。
- 异常映射：命令不可执行 → `RunnerException`（脱敏，不含完整命令）。

**（4）`verify-runner.ps1`**
- 入口：`powershell -ExecutionPolicy Bypass -File scripts/verify-runner.ps1`。
- 业务说明：启动前校验 jar 时效，拉起后端，跑并发成功/失败/证据断言，finally 恢复环境并提示清理。
- 前置条件：Local MySQL 可用、node/npm/java 可执行、jar 已打包且新于源码。
- 后置条件：恢复 `ENGINE_MODE/SERVER_PORT/APP_ENV`；清理本地证据目录；不删除数据库记录。

## 2.3 数据模型

### 2.3.1 设计目标

- **无表结构变更**：本轮不新增表、不改字段，复用既有 `submissions`、`score_items`、`evidence_artifacts`。
- 兼容性目标：后端仅「读取已有字段 + 计算展示口径」，不改变持久化含义；`score_items.score` 仍为非空列（待人工项以 0 占位但不计入 AI 总分，沿用既有约定）。
- 容量/性能目标：日志统一上限 1MB，避免证据膨胀与 Prompt 过大；pump 有界等待不延长既有 Runner 超时。

### 2.3.2 模型实现

本轮无新增领域对象；涉及字段沿用既有模型：

```plantuml
@startuml
class Submission {
  finalScore : Double
  totalScore : Double
  status : SubmissionStatus
}
class ScoreItem {
  score : double
  aiScore : Double
  evaluationStatus : String
  evaluationReason : String
}
class EvidenceArtifact {
  fileName : String
  type : String
  sizeBytes : long
}
Submission "1" o-- "many" ScoreItem
Submission "1" o-- "many" EvidenceArtifact
@enduml
```

- 关系与生命周期：一次提交聚合多条评分项与证据产物；证据在 Runner 完成时落库，失败时落 `failure.log`。
- 展示口径映射：`finalScore` 有值 → 终评；否则 `scoreAvailable && totalScore!=null` → AI 初评；否则待人工评分。前端不写库，纯展示推导。
- 持久化策略：沿用 JPA `ddl-auto: update`，不新增 DDL；`target/skillproof-backend.jar` 需重新打包以包含本轮逻辑。
---

# 三、兼容性、测试与验证

## 3.1 数据/接口兼容性说明

| 兼容项 | 变更性质 | 兼容策略 |
| --- | --- | --- |
| `/api/submissions/{id}` 现有字段 | 无变更（只读消费） | 前端仅按 `finalScore/totalScore/scoreAvailable/aiTotalScore/autoScoredCount/manualRequiredCount` 判断展示，不改字段语义；旧客户端不受影响 |
| `score_items.score`（非空列） | 无变更 | 待人工评分项以 0 占位（保留数值兼容），但 **不计入 AI 总分**；沿用既有 `evaluationStatus=MANUAL_REQUIRED` 约定 |
| `score_items.evaluationStatus/evaluationReason` | 无变更 | 旧数据缺省视为 `AUTO_EVALUATED`，向后兼容 |
| `skillproof.env` 默认值 | 行为变更：默认 `prod`（原可能 dev） | 现有部署/CI 若不设 `APP_ENV` 将进入生产校验，需显式设 `APP_ENV=dev` 或满足 prod 要求；测试配置固定 `skillproof.env=dev` |
| JWT_SECRET 强度校验 | 收紧：拒绝空/默认/短于 32 字符 | 现使用默认或短密钥的环境须替换为强随机密钥；仅影响 prod 分支，dev 分支不受影响 |
| 日志上限 `LOG_BYTE_LIMIT` | 由不一致收敛为单常量 1MB | 仅内部常量，无对外契约；README 同步说明 |
| `verify-runner.ps1` 环境变量 | 新增临时设置并恢复 | `finally` 恢复原值，不污染调用方环境 |

结论：**对外接口零破坏性变更**，无 DDL 变更、无数据迁移；仅配置默认值与密钥校验为有意的安全收紧。

## 3.2 测试策略与新增测试清单

测试分三层：后端单元测试（`mvn -o test`，共 **62** 个，0 skipped）、前端构建（`npm run build`）、端到端验收脚本（`verify-runner.ps1`）。

| 新增/关联测试 | 用例 | 关键断言 | 前置依赖 |
| --- | --- | --- | --- |
| `RunnerLogPumpTest#pumpWaitsSoTailIsComplete` | 子进程输出接近上限（1MB-4KB）后写尾标记退出 | `awaitPump` 后 `build.log` 以 `TAIL_COMPLETE_MARKER_9f3a` 结尾；join 后文件大小稳定；不含「后续输出已截断」 | 需要 node；无则 `Assumptions` 跳过（不伪造） |
| `RunnerLogPumpTest#pumpTruncatesBeyondLimitWithCompleteNotice` | 子进程输出超过上限（1MB+200KB） | 日志含完整截断提示；join 后大小稳定 | 需要 node；无则跳过 |
| `ProductionConfigValidatorTest#devMockIsAllowed` | `dev+mock+默认密钥` | 不抛异常 | 无 |
| `ProductionConfigValidatorTest#prodMockIsRejected` | `prod+mock+强密钥` | 抛 `IllegalStateException` | 无 |
| `ProductionConfigValidatorTest#prodDefaultJwtSecretIsRejected` | `prod+runner+默认/空密钥` | 抛异常 | 无 |
| `ProductionConfigValidatorTest#prodRunnerWithCustomSecretIsAllowed` | `prod+runner+强密钥` | 不抛异常 | 无 |
| `ProductionConfigValidatorTest#blankEnvFailsClosedAsProd` | `null/空白 env` | mock 拒绝、runner+强密钥通过 | 无 |
| `ProductionConfigValidatorTest#prodShortJwtSecretIsRejected` | 短密钥/31 字符/32 字符 | 31 拒绝、32 通过 | 无 |
| `RunnerProcessTreeTest`（关联） | 进程树终止 | 后代进程被终止 | 需 node/cmd |
| `RunnerCodeDetailsTest`（关联） | 评分项细节 | 关键字段正确 | 无 |

前端 P0-1 验收（逻辑级）：构造 `finalScore=null、scoreAvailable=false、totalScore=0`，断言 `hasDisplayScore=false`、`displayScore=null`、模板渲染「—/待人工评分」而非 0。

## 3.3 验证步骤

| 序号 | 命令 | 预期结果 |
| --- | --- | --- |
| 1 | `cd backend; mvn -o -q test` | 62 个测试全部通过、0 skipped（Node 缺失时 pump 用例按 assume 跳过） |
| 2 | `cd frontend; npm run build` | 构建成功（116 modules） |
| 3 | `cd backend; mvn -o -q -DskipTests package` | 生成 `target/skillproof-backend.jar`，其时间晚于本轮所有源码修改时间 |
| 4 | 本地启动 smoke：设 `APP_ENV=dev; ENGINE_MODE=mock` 启动 | 可正常启动与演示；`/api/health` 返回 mock |
| 5 | Runner smoke：设 `APP_ENV=dev; ENGINE_MODE=runner`（或 `prod+runner+强 JWT_SECRET`）启动 | 启动成功；`/api/health` 的 `engineMode=runner`、`runnerEnabled=true`、`capabilities` 含「README 检查」 |
| 6 | 不设置 `APP_ENV` 启动 | 进入 prod 校验：`ENGINE_MODE=mock` 时**启动失败**（fail-closed） |
| 7 | `powershell -ExecutionPolicy Bypass -File scripts/verify-runner.ps1` | jar 时效校验通过；并发 2 提交 SCORED、README 自动满分、fixture 不存在 FAILED、证据 ≥6；结束输出 taskId/submissionId 与清理提示 |

补充校验：确认 `target/skillproof-backend.jar` 的 `LastWriteTime` 晚于 `backend/src/main` 与 `pom.xml` 最新修改时间（脚本第 71-87 行会拦截过期 jar）。

## 3.4 风险与回滚点

| 风险 | 影响 | 缓解 | 回滚点 |
| --- | --- | --- | --- |
| 1MB 上限截断超长构建日志 | 尾部日志丢失（但保留截断提示） | 单常量 `LOG_BYTE_LIMIT`，按需调整一处；截断提示完整写出 | 调整常量后重新打包 |
| `awaitPump` 15s 有界等待在极端慢 IO 下中断 | 极少尾部未写完 | 超时仅告警并 interrupt，不阻塞主流程；`killProcessTree` 已先终止进程 | 提高 `PUMP_JOIN_TIMEOUT_MS` |
| `APP_ENV` 默认 prod fail-closed 导致未配置环境启动失败 | 本地/旧流水线启动中断 | README 明确、测试配置固定 dev、脚本显式设置 | 临时显式 `APP_ENV=dev`（仅本地）；或回退 application.yml 默认值 |
| JWT 拒绝短/默认密钥 | 旧环境需更换密钥 | 仅 prod 分支生效，dev 不受影响；README 说明 | 配置强随机 32+ 字符密钥 |
| 脚本 jar 时效校验在频繁开发时误拦 | 需重新打包 | 错误信息提示 `mvn -o -q -DskipTests package` | 按提示重打包 |
| 未改动的证据目录/DB 残留 | QA 记录堆积 | 脚本输出清理提示；本地证据目录自动清理 | 按 taskId/submissionId 人工清理数据库 |

总体回滚策略：本轮改动均为源码/配置/脚本/文档类，**无 DDL 变更、无数据迁移**，通过 Git 回退代码即可；回滚不需数据库操作。重打包顺序：`mvn -o -q -DskipTests package` → 重新启动。所有未完成项（云部署、Docker 沙箱、真实 SSIM/Playwright/ESLint/Lighthouse 等）保持「未实现」标注，不纳入本轮验收。