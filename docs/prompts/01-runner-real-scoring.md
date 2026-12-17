# 给 CodeArts 的提示词｜01 Runner 真实自动评分

> 使用方式：把本文件从「任务」开始完整交给 CodeArts Agent。仓库为 `C:\Users\lx\Desktop\vocational_training_assessment`。开始前先实际阅读相关源码、测试、`README.md` 和 `scripts/verify-runner.ps1`，以当前代码为准；如果发现与下列“当前基线”不一致，以源码为准并在最终报告中说明。

## 任务

把 SkillProof 的 Runner 从“只自动检查 README”升级为**真实执行、证据可追溯、无法执行时不伪造成绩**的 Web 实训自动评分引擎。目标是让 WEB-101 这类 Web 前端任务在 Runner 模式下对可验证指标自动给分，同时保留教师复核和人工指标。

本任务只做 Web 前端真实评分与可信性，不负责 Java/SQL 任务类型、持久化队列、防作弊、教学管理、真实 AI 模型或任何云部署；这些由后续提示词单独完成。

## 当前基线（2026-12-15）

- Spring Boot 4.1.2 / Java 21（JDK 25 可编译）/ MySQL 9.7 / Vue 3.5 / Vite 8；64 个后端测试通过，前端 `npm run build` 通过。
- `RunnerEvaluationEngine` 会真实复制/拉取源码、`npm install --ignore-scripts`、`npm run build`、启动预览、三视口截图、收集 build.log/console.log/test-report.txt 并保存证据。
- `RubricScoringPolicy.RUNNER_REAL_METRICS` 当前只有 `readme`；`RunnerEvaluationEngine.evaluateItem` 只对 README 自动评分，其余 metric 全部 `MANUAL_REQUIRED`。这是有意建立的诚实基线，不要回退。
- `EvidenceArtifact` 已有按提交保存证据、sha256 与鉴权读取的基础；`/api/health` 有 `capabilities`、`runnerEnabled` 等诚实声明。
- Runner 当前在本机 Windows 宿主机执行，不是容器沙箱；本任务不改变“只适合可信输入/本地演示”的安全边界。
- 本机已安装 Edge（`C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe`）；Playwright 可能不在项目依赖中，需要由你在实现中正确声明并运行，缺失时如实标注。

## 硬约束

- 不重做已有认证、RBAC、任务生命周期、rubric 自定义编辑、复核历史、审计、分页统计和证据接口；保持现有 API 字段兼容，只增不破坏。
- 不删除或弱化已有测试；不把 `MANUAL_REQUIRED` 改成假装自动通过；工具不存在、参考资产不存在、测试脚本不存在时必须 `MANUAL_REQUIRED`，绝不编造分数或证据。
- 不接入任何云服务、不写密钥、不部署，不使用 OBS/CCE/CodeArts Webhook；不改动 Java/DB Runner（后续任务）。
- 真实学生代码仍可能含恶意内容：保留已有地址校验、`npm install --ignore-scripts`、路径限制、超时和清理；不要引入执行学生自带测试脚本作为“可信验收”的漏洞。
- 评分规则必须可解释、可复现，并写入 `README.md` 的“Runner 能力与评分口径”一节。

## 必须实现的内容

### 1. 任务级评分 Profile 与可信参考资产

建立最小、显式的 Web Runner Profile，不要根据任务标题或任意编号猜能力。建议放在 `backend/src/test/resources/fixtures/profiles/web-101/`（可适配现有 fixtures-dir 约定）：

- `profile.json`：适用 metric、参考图/验收脚本路径、权重/阈值、启用开关；对缺失的可选工具明确声明。
- 参考截图：用**已知正确的 fixture 页面**在 1440、768、375 视口生成，提交到服务端 fixture 目录；**不要复制到学生 workspace**。参考图为空时 SSIM 必须 manual，不得用截图存在冒充还原度。
- 受信任的 Playwright 验收脚本：针对 fixture 的真实交互，至少覆盖商品搜索、加入购物车、空态/路由这三个 rubric 项；脚本和期望值来自服务端 profile，不能来自学生仓库。每个验收点应有稳定 id，能与 rubric item code 对应。
- 允许 WEB-101 内置任务通过 profile 自动评分；对没有 profile 的自定义任务不得乱套 WEB-101 的检查。可以给 `TrainingTask` 增加可空 `runnerProfile`（并在任务 API/前端保留可选项），也可以采用等效的清晰解析方式，但必须在 README 记录，并保持旧任务兼容。

### 2. 真实指标执行器

为 Web 前端实现可执行、可测试的 metric evaluator（建议独立的 `service/runner` 包和统一结果对象）：

必须优先落地的指标：

1. **README**：保留现有真实读取、文件名、字符数、运行/安装说明证据和真实 0/满分逻辑。
2. **SSIM**：真实截图与参考图逐视口计算结构相似度；用真实库或经过单测的实现，禁止用文件存在/字节数/哈希相等冒充。每个视口输出相似度、阈值、是否达标，写入证据报告 artifact。阈值和分数换算必须固定并记录。
3. **Playwright（功能验收）**：用受信任脚本对真实预览页面执行交互；按通过点/总点换算，输出每个验收点结果、失败原因和 trace/HTML/截图（至少可读 JSON 报告）。页面打不开或脚本本身不可用要和“学生功能做错”区分。
4. **ESLint**：仅当工作区具备可执行的 ESLint 配置/依赖且能真实运行时执行；按错误/警告规则计分；不具备条件时 manual，不得凭空 0 分或满分。
5. **Lighthouse**：真实运行 Lighthouse 获取可访问性/性能数据；按可复现公式给分；工具不可用时 manual。
6. **axe**：在真实预览页面注入 axe-core 或等效真实可访问性检查，按违规点计分；不可用时 manual。

以下 metric 本轮保持 `MANUAL_REQUIRED`：`Static Analysis`、`Git`、`SonarQube`、`Review`、`Manual` 及未知 metric（Git 历史留到过程证据任务）。如果某项无法在当前 Windows 环境稳定执行，按“诚实降级为 manual”实现并在最终报告中列出原因，不要用假结果凑数量。

### 3. 评分策略、证据和结果合同

- 新增统一 `MetricEvaluation`（或等效）结果：`AUTO_EVALUATED` / `MANUAL_REQUIRED` / `EXECUTION_FAILED` 的语义要清晰；只有真实执行且输入完整才能 `AUTO_EVALUATED`。
- 每个自动评分项必须带：分数、满分、eval status、source、简短 reason/comment、工具/执行信息（如退出码/版本/阈值），并关联可鉴权读取的真实证据 artifact（报告 JSON、截图、日志、验收结果等）。`EvidenceArtifact` 新增必要的 type（如 `metric-report`、`acceptance-report`、`reference-compare`）即可；不要破坏现有 artifact API。
- 更新 `RubricScoringPolicy`/`RubricMetricCapabilities`：只把实际可执行的 metric 纳入自动策略；当执行器报告不可用或 profile 缺失时降级 manual。旧提交的 `rubricSnapshot` 和历史分数不得因规则变化被悄悄重算。
- 总分只汇总真实的自动项；全人工或没有自动项时沿用现有 `scoreAvailable=false`、`totalScore=null` 口径，前端显示“待人工评分”，不得显示 0 分误导。
- Runner 失败边界：构建失败、仓库无法拉取、预览无法启动时保留证据并将评测标记为 `FAILED`（或按现有失败语义），不得把所有项标成 0 假装完成；个别可选指标不可用则降级 manual，整体评测仍可完成。说明两种路径并测试。
- 证据必须在事务边界内正确保存；重复评测同一提交应清理旧证据/旧评分项或使用明确版本，不能出现重复 artifact 或半新半旧。

### 4. 前端、健康检查与脚本

- 提交详情：自动/人工 badge 清晰；每个自动评分项可展开/打开对应证据；三视口截图、构建日志、验收报告可读；失败项显示真实原因。保留现有证据卡片。
- `/api/health` 的 capabilities 与 runner 状态必须与真实能力一致；README 增加能力矩阵、阈值/公式、安装工具说明（含 Playwright/Lighthouse/axe 依赖）与验收结果。
- 更新 `scripts/verify-runner.ps1`，让 WEB-101 的真实自动评分被实际验证，并验证“缺失 profile/工具时不会假自动”。脚本要保留进程树清理、端口释放、失败时非零退出；只清理本次创建的进程/记录。

## 验收与验证

至少做到并报告实际输出：

1. `mvn -o -q test` 全部通过；新增单测覆盖：SSIM 评分边界、功能验收计分、缺失资产/工具降级 manual、自动项总分、失败路径、历史 rubricSnapshot 不重算、无伪造自动项。
2. `npm run build` 通过。
3. `mvn -o -q -DskipTests package` 成功，jar 晚于所有修改源文件。
4. 在 `APP_ENV=dev ENGINE_MODE=runner` 下用新 jar 或 `verify-runner.ps1` 验证：`fixture://web-101` 真实自动项达到预期、三视口截图/报告/证据可读、至少一个自动项不是 README；错误 fixture（如 `fixture://does-not-exist`）明确 FAILED；清理后端口释放。
5. 前端提交详情实际可见自动项和证据（可手工打开页面或用浏览器检查）。
6. 最终报告按“改动文件 / 新 API 或配置 / 新增依赖 / 测试与命令实际结果 / 已知限制”列出。禁止只说“已完成”。

## 明确不做

多任务类型（Java/SQL）、Redis 队列、过程事件/防作弊、教学管理、真实 AI 模型、云部署、Linux/ECS 适配、Docker/低权限沙箱、OBS/CodeArts 对接。
