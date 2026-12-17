# SkillProof 五大收尾修复 · 编码任务规划（tasks.md）

> 本文件为第三阶段「编码任务规划」产出，输入为第二阶段 `docs/specs/final-fixes/design.md` 与用户已确认需求（P0-1、P0-2、P1-1、P1-2、P2-1）。
> 说明：`docs/specs/final-fixes/` 目录下无独立 `spec.md`，需求以用户在本阶段消息中给出的「已确认需求」为权威来源，与 design.md 的「现状核对表」逐条对应。
> 定位：design.md 经源码核对确认五项需求在当前存量代码中均已落地并有测试。因此本任务清单是**以「逐项核验 + 完整验证」双轨**推进的收尾任务：既逐条读取源码/测试核对实现与需求是否一致（发现缺口则修复），又必须**实际执行**构建/测试/打包/smoke 验证，严禁伪造结果。

## 前置约束（执行前必读）

- **不回退**：Mock 标识、AI 状态门禁、Rubric 历史快照、自定义 rubric 编辑器均保持不变。
- **不伪造**：不伪造评分、不伪造日志、不删除测试、不降低断言、不把「未实现」写成「已实现」。
- **不改动不相关页面与 API**：保持现有接口字段兼容，仅「只增不删」。
- **明确不在本轮范围**：云部署 ECS/CCE、OBS/Redis/CodeArts Webhook、Linux/ESC 浏览器路径适配、Docker/低权限沙箱、真实 SSIM/Playwright/ESLint/Lighthouse 自动评分。
- **命名与配置约定**：Java 用 camelCase；配置项 kebab-case + 环境变量覆盖（如 `skillproof.env: ${APP_ENV:prod}`）；枚举值大写（`MANUAL_REQUIRED`/`AUTO_EVALUATED`）；后端错误消息与 UI 文案用中文（「待人工评分」「Runner 已禁用」「模板回退」）。
- **验证环境**：Node 24.21.0 已可用；`mvn` 需离线（`-o`）可运行；本地 MySQL 可用（仅任务 9/10 需要）。

---

## 一、逐项源码核验与缺口修复

> 原则：逐条读取源码/测试并核对是否与需求一致（含边界条件、常量值、模板分支）；一切核验结论须有具体文件与行号依据。发现缺口才修复，不重做既有功能。

### 任务 1：P0-1 前端分数显示防御核验

- **任务目标**：确认「finalScore 非空优先显示教师终评（含真实 0 分）→ 否则 scoreAvailable && totalScore != null 显示 AI 初评 → 其余不渲染 ScoreRing、显示『—/待人工评分』；displayScore 不得以 0 作为未知回退」在模板与 computed 中完全落实。
- **涉及文件**：`frontend/src/views/SubmissionDetailView.vue`
- **具体步骤**：
  - [ ] 读取 `SubmissionDetailView.vue:41-51`，核对 `hasDisplayScore`：`finalScore != null → true`；否则 `scoreAvailable && totalScore != null`；`detail` 为空 → false。
  - [ ] 核对 `displayScore`：命中 `finalScore != null` 返回 `finalScore`；命中 `scoreAvailable && totalScore != null` 返回 `totalScore`；其余 `return null`（**确认不存在 `return 0` 或 `|| 0` 回退**）。
  - [ ] 读取模板 `SubmissionDetailView.vue:286-292`，核对 `ScoreRing` 仅 `v-if="hasDisplayScore"` 渲染；`v-else` 分支 `.score-ring-empty` 显示 `—` 与「待人工评分」。
  - [ ] 核对副标题口径 `detail.finalScore != null ? '教师终评' : (detail.scoreAvailable ? 'AI 初评' : '待人工评分')`（第 288 行）。
  - [ ] 核对验收用例：`finalScore=null、scoreAvailable=false、totalScore=0` → `hasDisplayScore=false`、`displayScore=null`（不显示 0），模板渲染「—/待人工评分」。
  - [ ] 如发现分支缺失或 0 回退，仅针对该缺口修复，保持其余逻辑不变。
- **验收标准**：上述 3 处判断（hasDisplayScore / displayScore / 模板分支）与需求 100% 一致，无任何以 0 表示「未知」的路径；缺陷修复后 `npm run build` 通过（回归由任务 7 执行）。
- **依赖关系**：无前置；结论供任务 11 复用。
- **预期验证命令**：`grep -n "hasDisplayScore\|displayScore\|score-ring-empty" frontend/src/views/SubmissionDetailView.vue`（人工比对行号）。

### 任务 2：P0-2 Runner 日志 pump 线程同步核验

- **任务目标**：确认日志上限为单常量 1MB、pump 线程与 Process 关联、进程结束前有界等待 pump（15s）、预览 server kill 后先等日志线程再 trim/saveArtifacts，并有可重复测试覆盖「接近/超过上限尾部完整、无并发截断」。
- **涉及文件**：`backend/src/main/java/com/skillproof/service/RunnerEvaluationEngine.java`、`backend/src/test/java/com/skillproof/service/RunnerLogPumpTest.java`、`backend/src/test/java/com/skillproof/service/RunnerProcessTreeTest.java`
- **具体步骤**：
  - [ ] 核对 `LOG_BYTE_LIMIT = 1_048_576L`（第 51 行），且 `pumpLog`（406 行）与 `trim`（793-795 行）共用该常量，确认无第二处 2MB/1MB 不一致。
  - [ ] 核对 `PUMP_THREADS` 为 `ConcurrentHashMap<Process,Thread>`（55 行），`startProcess` 登记（399 行）、`awaitPump` 移除（444 行）。
  - [ ] 核对 `PUMP_JOIN_TIMEOUT_MS = 15_000L`（53 行）。
  - [ ] 核对 `awaitPump`（440-457 行）：`join(timeoutMs)` 有界等待；仍存活则 `log.warn` + `pump.interrupt()`；不无限阻塞。
  - [ ] 核对 `runCommand/runProcess` 在 `waitFor` 后（正常结束与超时 kill 后）均调用 `awaitPump`（248-253、359-364 行）。
  - [ ] 核对预览 server 时序 `killProcessTree(server) → awaitPump(server) → trim(consoleLog) → saveArtifacts`（144-150、187-188 行）。
  - [ ] 核对 `RunnerLogPumpTest` 两个用例：`pumpWaitsSoTailIsComplete`（45-56 行断言尾部以 `TAIL_COMPLETE_MARKER_9f3a` 结尾、join 后大小稳定、不含截断提示）、`pumpTruncatesBeyondLimitWithCompleteNotice`（77-84 行断言含「后续输出已截断」、join 后大小稳定）；确认 Node 缺失时 `Assumptions` 跳过而非伪造。
  - [ ] 核对 `RunnerProcessTreeTest` 仍存在且未削弱进程树终止断言。
- **验收标准**：常量值与行号一致、调用时序完整、两测试断言完整未降低；如发现缺口仅修复对应处，不新增无关改动。
- **依赖关系**：无前置；测试执行由任务 6 覆盖。
- **预期验证命令**：`grep -n "LOG_BYTE_LIMIT\|PUMP_JOIN_TIMEOUT_MS\|PUMP_THREADS\|awaitPump\|后续输出已截断" backend/src/main/java/com/skillproof/service/RunnerEvaluationEngine.java`。

### 任务 3：P1-1 APP_ENV fail-closed 核验

- **任务目标**：确认 `skillproof.env` 默认 `prod`、本地/测试显式 `dev`、production 强制 `ENGINE_MODE=runner`、JWT 拒绝空/默认串/短于 32 字符，并有完整边界测试。
- **涉及文件**：`backend/src/main/resources/application.yml`、`backend/src/main/java/com/skillproof/service/ProductionConfigValidator.java`、`backend/src/test/resources/application.properties`、`backend/src/test/java/com/skillproof/service/ProductionConfigValidatorTest.java`
- **具体步骤**：
  - [ ] 核对 `application.yml:32` 为 `env: ${APP_ENV:prod}`，`engine.mode: ${ENGINE_MODE:mock}`（38-39 行）。
  - [ ] 核对 `ProductionConfigValidator.validate`：空/null env 按 prod fail-closed（40 行）、非 prod 放行（41-43）、非 runner 拒绝（44-47）、密钥空/默认串拒绝（48-51）、`trim().length() < 32` 拒绝（52-55）。
  - [ ] 核对 `DEFAULT_JWT_SECRET`、`MIN_JWT_SECRET_LENGTH = 32` 为 `public static final`（17-18、35 行），消息为中文。
  - [ ] 核对 `backend/src/test/resources/application.properties` 含 `skillproof.env=dev`、`skillproof.engine.mode=mock`。
  - [ ] 核对 `ProductionConfigValidatorTest` 6 个用例：`devMockIsAllowed`、`prodMockIsRejected`、`prodDefaultJwtSecretIsRejected`、`prodRunnerWithCustomSecretIsAllowed`、`blankEnvFailsClosedAsProd`、`prodShortJwtSecretIsRejected`（含 31/32 字符边界）。
- **验收标准**：默认 prod fail-closed 生效、6 个用例齐全且断言覆盖空 env 与 31/32 长度边界；缺口仅修复对应点。
- **依赖关系**：无前置；测试执行由任务 6 覆盖。
- **预期验证命令**：`mvn -o -q test -Dtest=ProductionConfigValidatorTest`（工作目录 `backend`）。

### 任务 4：P1-2 验收脚本加固核验

- **任务目标**：确认 `verify-runner.ps1` 启动前校验 jar 晚于 `backend/src/main` 与 `pom.xml`、`APP_ENV` 显式设置并在 `finally` 恢复、保留并发成功/README 自动分/fixture 不存在 FAILED/证据数量检查，结束输出 taskId/submissionId 与清理提示。
- **涉及文件**：`scripts/verify-runner.ps1`
- **具体步骤**：
  - [ ] 核对 jar 存在性与 `LastWriteTime` 晚于 `backend/src/main` 与 `pom.xml` 最新修改时间，过期直接 `throw` 并提示 `mvn -o -q -DskipTests package`（71-87 行）。
  - [ ] 核对 `try` 内显式设 `$env:APP_ENV="dev"`、`$env:ENGINE_MODE="runner"`、`$env:SERVER_PORT=8084`（102-105 行），`finally` 恢复旧值或删除（215-217 行）。
  - [ ] 核对断言保留：并发 2 提交 SCORED、README 满分且 `AUTO_EVALUATED`、其余指标不得出现 `AUTO_EVALUATED`（未实现项待人工）、fixture 不存在 FAILED 且摘要含原因、证据文件名清单与数量 ≥6（127-198 行）。
  - [ ] 核对 `finally` 输出 `QA 清理提示：taskId=...; submissionIds=...`，仅清理本地 `data/evidence/<id>`，不删库（205-222 行）。
- **验收标准**：所有上述断言与环境隔离均保留，无删除/削弱；缺口仅修复对应点。脚本实际运行由任务 9 执行。
- **依赖关系**：脚本运行时依赖任务 8 产出的新 jar（且 jar 晚于源码）。
- **预期验证命令**：`grep -n "LastWriteTime\|APP_ENV\|ENGINE_MODE\|Assert-RunnerSuccess\|QA 清理提示" scripts/verify-runner.ps1`（人工比对）。

### 任务 5：P2-1 文档与代码一致性核验

- **任务目标**：确认 README 的测试数量、日志上限说明、未实现项清单与代码真实一致，且未把未完成项写成「已实现」。
- **涉及文件**：`README.md`
- **具体步骤**：
  - [ ] 核对测试数量记录为 **62**（249、284 行），与任务 6 实际执行数量一致。
  - [ ] 核对日志上限说明与代码一致：单常量 `LOG_BYTE_LIMIT = 1MB`、截断提示完整、无 2MB/1MB 不一致表述（280 行）。
  - [ ] 核对「本轮明确未实现（不得视为已完成）」清单含：华为云 ECS/CCE、OBS/Redis/CodeArts Webhook、Linux/ECS 浏览器截图路径、Docker/低权限沙箱、真实 SSIM/Playwright/ESLint/Lighthouse/axe 自动评分（272、286-287 行）。
  - [ ] 核对 verify-runner 清理方式说明（脚本不删库，按 taskId/submissionId 人工清理）存在（283-285 行）。
  - [ ] 如实际执行（任务 6/9）与 README 数字/结论不一致，同步修订文档为真实值。
- **验收标准**：README 中测试数、日志上限、未实现清单与代码及实际执行结果三者一致；无夸大或「已完成」措辞。
- **依赖关系**：最终数值以任务 6、任务 9 实际结果为准，必要时回改本任务。
- **预期验证命令**：`grep -n "62\|LOG_BYTE_LIMIT\|1MB\|未实现" README.md`（人工比对）。

---

## 二、完整构建与验证（必须实际执行，禁止伪造）

> 原则：本组任务必须真实运行命令并记录真实输出/退出码；任何失败如实记录并修复后重跑，不得以跳过/伪造替代。

### 任务 6：后端单元测试全量执行

- **任务目标**：实际运行后端全部单元测试，确认全部通过且数量与 README（62）一致、无 skipped（Node 缺失时 pump 用例按 assume 跳过需如实记录原因）。
- **涉及文件**：`backend/`（`src/test` 全部）
- **具体步骤**：
  - [ ] 执行 `mvn -o -q test`。
  - [ ] 记录实际测试数（tests run）、失败数、错误数、skipped 数。
  - [ ] 若 pump 用例被 `Assumptions` 跳过，确认是「Node 不可用」并记录；若因断言失败则修复后重跑，不得删除测试或降低断言。
  - [ ] 将实际数量与 README 的 62 比对，不一致则回到任务 5 同步文档。
- **验收标准**：`mvn -o -q test` 退出码为 0；tests run 与 README 一致（预期 62），failures=0、errors=0；skipped 仅来自 Node 缺失的 assume。
- **依赖关系**：依赖任务 1-3 核验无未修复缺口。
- **预期验证命令**：`cd backend && mvn -o -q test`。

### 任务 7：前端生产构建

- **任务目标**：实际运行前端生产构建，确认 P0-1 改动（含修复）不破坏编译，产物正常生成。
- **涉及文件**：`frontend/`
- **具体步骤**：
  - [ ] 执行 `npm run build`。
  - [ ] 记录构建结果与模块数（预期 116 modules）。
  - [ ] 若构建失败，定位并修复（仅限本需求相关或不冲突），重跑至通过。
- **验收标准**：`npm run build` 退出码 0、构建成功、无编译错误。
- **依赖关系**：依赖任务 1 核验/修复完成。
- **预期验证命令**：`cd frontend && npm run build`。

### 任务 8：后端打包与 jar 时效核对

- **任务目标**：实际打包生成可运行 jar，并确认 `target/skillproof-backend.jar` 修改时间晚于本轮所有源码修改时间（避免测到旧代码）。
- **涉及文件**：`backend/target/skillproof-backend.jar`、`backend/src/main`、`backend/pom.xml`
- **具体步骤**：
  - [ ] 执行 `mvn -o -q -DskipTests package`。
  - [ ] 记录 `target/skillproof-backend.jar` 的 `LastWriteTime`。
  - [ ] 对比 `backend/src/main` 与 `backend/pom.xml` 最新修改时间，确认 jar 不早于源码。
  - [ ] 若 jar 早于源码，重新打包。
- **验收标准**：jar 生成成功；jar `LastWriteTime` ≥ `backend/src/main` 与 `pom.xml` 最新修改时间。
- **依赖关系**：依赖任务 6 通过（保证源码稳定）；为任务 9 提供新 jar。
- **预期验证命令**：`cd backend && mvn -o -q -DskipTests package`；随后 `powershell -Command "Get-Item backend/target/skillproof-backend.jar | Select LastWriteTime"` 与源码时间比对。

### 任务 9：ENGINE_MODE=runner 本地端到端 smoke

- **任务目标**：以真实 Runner 模式启动并跑通端到端验收：健康检查为 runner、并发成功、README 自动满分、fixture 不存在 FAILED、证据数量达标，并输出 taskId/submissionId 与清理提示。
- **涉及文件**：`scripts/verify-runner.ps1`、后端运行实例、`backend/data/evidence/`
- **具体步骤**：
  - [ ] 优先使用 `scripts/verify-runner.ps1` 执行（其内部会做 jar 时效校验、显式 `APP_ENV=dev ENGINE_MODE=runner`、并发/失败/证据断言、finally 恢复与清理提示）。
  - [ ] 或等价方式：显式 `APP_ENV=dev ENGINE_MODE=runner` 启动，校验 `/api/health` 的 `engineMode=runner`、`runnerEnabled=true`、`capabilities` 含「README 检查」。
  - [ ] 记录并发 2 提交结果、README 得分、fixture 不存在状态（应 FAILED）、证据数量（应 ≥6）。
  - [ ] 记录脚本输出的 `taskId` 与 `submissionIds` 及 QA 清理提示。
  - [ ] 若因本地 MySQL/浏览器缺失无法运行，如实标记「环境不具备」并记录，不得伪造通过。
- **验收标准**：health 断言通过；并发成功两笔均 SCORED；README 满分；fixture 不存在为 FAILED 且含原因；证据 ≥6；输出 taskId/submissionId 与清理提示；进程在 finally 被停止、本地证据目录被清理。
- **依赖关系**：依赖任务 8 的新 jar 与任务 4 脚本核验完成；依赖本地 MySQL 可用。
- **预期验证命令**：`powershell -ExecutionPolicy Bypass -File scripts/verify-runner.ps1`。

### 任务 10：fail-closed 启动行为验证

- **任务目标**：确认未显式设置 `APP_ENV` 时按生产 fail-closed——`ENGINE_MODE=mock` 启动必然失败（拒绝静默降级）。
- **涉及文件**：`backend/` 运行配置、`ProductionConfigValidator`
- **具体步骤**：
  - [ ] 不设置 `APP_ENV`（或置空）并设 `ENGINE_MODE=mock` 启动后端，观察是否因 `IllegalStateException` 启动失败。
  - [ ] 记录失败日志摘要（应含「禁止使用 Mock 评测引擎」类中文提示）。
  - [ ] 对照组：设 `APP_ENV=dev ENGINE_MODE=mock` 可正常启动（本地演示路径不被误伤）。
- **验收标准**：未设 `APP_ENV` + `mock` → 启动失败且为配置校验拒绝；`APP_ENV=dev` + `mock` → 正常启动。
- **依赖关系**：依赖任务 3 核验完成；依赖任务 8 的 jar 或可运行组件。
- **预期验证命令**：`cd backend && set "ENGINE_MODE=mock" && java -jar target/skillproof-backend.jar`（预期启动失败并打印拒绝原因；对照组加 `set APP_ENV=dev` 后正常启动）。

### 任务 11：P0-1 前端「不显示 0」数据级确认

- **任务目标**：以 `finalScore=null、scoreAvailable=false、totalScore=0` 数据确认前端不渲染 0，而是显示「—/待人工评分」。
- **涉及文件**：`frontend/src/views/SubmissionDetailView.vue`（consumed 字段 `finalScore/totalScore/scoreAvailable`）
- **具体步骤**：
  - [ ] 依据任务 1 的 computed 逻辑，构造输入 `{ finalScore: null, scoreAvailable: false, totalScore: 0 }`，确认 `hasDisplayScore=false`、`displayScore=null`。
  - [ ] 结合模板分支确认渲染走 `.score-ring-empty`（显示「—」+「待人工评分」），而非 `ScoreRing :score="0"`。
  - [ ] 如可运行前端：以该数据渲染提交详情页，实际观察不出现 0 分圆环。
  - [ ] 记录确认方式与结论（逻辑断言 / 浏览器实测）。
- **验收标准**：该数据下不出现 0 分展示，界面呈现「—/待人工评分」；结论有明确依据。
- **依赖关系**：依赖任务 1 核验与任务 7 构建通过。
- **预期验证命令**：人工/逻辑核对（对照 `displayScore` 返回 null 与模板 `v-if="hasDisplayScore"`）；如需运行：`cd frontend && npm run dev` 观察。

---

## 三、总体验收清单

> 全部勾选方可视为本轮收尾修复完成；未勾选项须在交付说明中列为「未完成/受限」。

- [ ] **P0-1**：`hasDisplayScore`/`displayScore`/模板分支与需求一致，`displayScore` 无 0 回退；`finalScore=null、scoreAvailable=false、totalScore=0` 显示「—/待人工评分」（任务 1、11）。
- [ ] **P0-2**：`LOG_BYTE_LIMIT=1MB` 单常量、`PUMP_THREADS` 关联、`awaitPump` 15s 有界、预览 server 先等日志再 trim/saveArtifacts；`RunnerLogPumpTest` 两用例断言尾部完整/截断提示未削弱（任务 2、6）。
- [ ] **P1-1**：`APP_ENV` 默认 `prod` fail-closed；production 强制 runner；JWT 拒绝空/默认/短于 32；6 个边界测试齐全（任务 3、6、10）。
- [ ] **P1-2**：`verify-runner.ps1` jar 时效校验、`APP_ENV` 显式设置并 finally 恢复、并发/README/fixture/证据断言保留、输出 taskId/submissionId 与清理提示（任务 4、9）。
- [ ] **P2-1**：README 测试数（62）、日志上限（1MB 单常量）、未实现项清单与代码及实测一致（任务 5、6、9）。
- [ ] **测试**：`mvn -o -q test` 通过，数量与 README 一致、0 失败 0 错误（skipped 仅 Node 缺失 assume）（任务 6）。
- [ ] **构建**：`npm run build` 通过（预期 116 modules）（任务 7）。
- [ ] **打包**：`mvn -o -q -DskipTests package` 成功，`target/skillproof-backend.jar` 晚于本轮所有源码修改时间（任务 8）。
- [ ] **Runner smoke**：`ENGINE_MODE=runner` 端到端通过（health=runner、并发成功、README 满分、fixture FAILED、证据 ≥6、输出清理提示）；若环境不具备需如实标注（任务 9）。
- [ ] **fail-closed**：未设 `APP_ENV`+`mock` 启动失败；`APP_ENV=dev`+`mock` 正常启动（任务 10）。
- [ ] **合规**：未回退 Mock 标识/AI 状态门禁/Rubric 历史快照/自定义 rubric 编辑器；未删除测试、未降低断言、未改动不相关页面/API、接口字段只增不删（全程）。
- [ ] **范围外**：云部署 ECS/CCE、OBS/Redis/CodeArts Webhook、Linux/ESC 截图适配、Docker/低权限沙箱、真实 SSIM/Playwright/ESLint/Lighthouse/axe 自动评分确认未纳入本轮且文档标注「未实现」。