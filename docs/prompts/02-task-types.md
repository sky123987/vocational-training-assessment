# 给 CodeArts 的提示词｜02 支持更多实训任务类型

> 在 01 完成后执行。仓库为 `C:\Users\lx\Desktop\vocational_training_assessment`；开始前先读取当前源码、测试、README 与 01 的最终报告。以下基线以 2026-12-15 为准，如与源码不一致以源码为准。

## 任务

让 SkillProof 从只会运行 Web 前端任务的 Runner 演进为**按任务类型选择评测器**的实训平台；在保持 WEB-101 回归通过的前提下，至少真实支持两种新类型：**Java 后端实训（JAVA-201）** 和 **SQL 实训（DB-301）**，并为以后新增类型留下清晰扩展点。

本任务只做任务类型、类型化 Runner 与最小示例 fixture；不做 01 中尚未完成的全部 Web 指标，不做 05 的持久化队列、06 的防作弊、07 的教学管理、08 的 AI 模型，也不做云端部署。

## 当前基线

- `TrainingTask` 目前没有 `taskType` 字段；`RubricCatalog` 有 `WEB-101`、`JAVA-201`、`DB-301` 三套 rubric，metric 中包含 JUnit、Maven、SQL、Diff、EXPLAIN、Actuator 等。
- `RunnerEvaluationEngine` 只实现 Web 流程：复制/拉取 → npm install → npm build → 预览 → 截图 → README/其他指标；`RubricScoringPolicy.RUNNER_REAL_METRICS` 当前只有 `readme`（如果 01 已完成，以 01 的真实指标清单为准）。
- `backend/src/test/resources/fixtures/web-101` 是 Web fixture；尚无 Java/SQL 的可信示例仓库、验收数据或执行器。
- 本机有 Maven 3.8.6、Java 21/25、MySQL 9.7；Docker 可用但 Docker Hub 不稳定。**初赛不部署、不依赖云服务**。
- 64 个后端测试、前端构建通过；不得破坏这些基线。

## 硬约束

- 新类型必须有真实执行和真实证据；没有 profile/工具/测试数据时一律 `MANUAL_REQUIRED` 或明确 `FAILED`，不得给假自动分。保留 01 建立的 `scoreAvailable=false`、`totalScore=null` 口径。
- 不破坏已有 Web 任务、认证/RBAC、任务生命周期、自定义 rubric、复核历史与审计；数据库变更必须可迁移（本项目使用 `ddl-auto=update` + 兼容迁移），旧任务/旧提交仍可打开。
- 不新增云依赖、不部署、不接 OBS/CodeArts；不执行不可信的 Docker 镜像或学生自带的评测脚本。
- 运行学生 Java/SQL 仍有宿主机执行风险；本任务按本地可信演示实现，README 必须明确“不是安全沙箱”，不要把它标成生产级隔离。

## 必须实现

### 1. 任务类型模型与兼容迁移

- 新增 `TaskType`（建议 `WEB_FRONTEND`、`JAVA_BACKEND`、`SQL`、`GENERAL`；可按现有领域模型微调，但必须稳定、可扩展）。
- `TrainingTask` 增加 `taskType`；`CreateTaskRequest`/`UpdateTaskRequest` 增加可选 `taskType`，任务摘要/详情返回它；旧 API 客户端不传时按 rubric/模板安全推断：WEB-101→WEB_FRONTEND、JAVA-201→JAVA_BACKEND、DB-301→SQL、未知→GENERAL，不得把未知任务误标成 Web。
- 启动时回填旧记录的空类型；重复执行要幂等。旧提交的 `rubricSnapshot`、分数和证据不重算。
- 任务 API 校验类型与 rubric 的兼容性（至少在明显不匹配时阻止或明确提示），前端任务管理显示类型过滤/徽章，创建/编辑可选择类型；保留自定义 rubric。

### 2. 类型化评测器与可信 profile

把“按任务类型选择 Runner”做成清晰结构（例如 `TaskTypeEvaluator` 接口或 Runner 内部分派），不要继续在一个类里无限堆 if；保留现有 `RunnerEvaluationEngine` 入口和配置名为兼容层亦可。每个 evaluator 必须：

- 读取任务/提交的 rubric 快照；只对 profile 声明的 metric 自动评分；
- 记录真实执行的命令、退出码、耗时、环境信息、关键日志与报告 artifact；
- 执行失败和“学生做得不对”区分，保留失败原因；
- 不访问其他学生/其他任务的文件；
- 用同一份 `verify-runner.ps1` 或新验证脚本能重复验收。

### 3. Java 后端类型（JAVA-201）

- 在服务端 fixtures 目录提供最小可信 Java 示例（不要依赖外部网络拉大量依赖；优先纯 JUnit，或使用已有本机 Maven 依赖并明确离线要求）：包含源码、测试、pom。再提供一个故意失败的 fixture 用于验证失败路径。
- Runner：复制/拉取仓库 → 实际 `mvn test`（或等效真实执行）→ 解析 surefire/JUnit 结果；保存 `build.log`、`test-report.txt`/JSON、失败堆栈摘要。若需要运行测试，按任务 profile 执行，不能拿学生自己写的“全部通过”文本当结果。
- 自动评分建议：测试通过率（JUnit/Maven/Review 等按 profile 映射）与编译/测试执行状态；Code coverage/Actuator 没有真实接入就不自动。通过 JUnit 结果换算分数，有明确公式和阈值；编译失败/测试失败与工具缺失区分。
- Java fixture 的 run/test 必须在当前 Windows + 本机 Maven 可执行；如 Maven 需要依赖缓存或联网，提供可离线可重复的验证方式并写 README；否则按 manual 处理，不得伪造测试报告。
- 失败路径：语法错误、失败单测、缺失 profile 或 Maven 不可用都不能标成 `SCORED` 满分。

### 4. SQL 类型（DB-301）

- 提供可信 fixture：建表脚本、种子数据、题目查询目标/参考结果；不得直接连接或修改 `skillproof` 生产业务库。
- 每个提交使用隔离的临时 schema/数据库（可选 H2 MySQL 兼容内存库、独立临时 MySQL schema 均可，但必须在 README 说明方言限制和生命周期）；只允许题目要求的语句，禁多语句/DDL/DML 逃逸、限制执行时间/行数，防止学生 SQL 修改其他 schema。
- Runner 实际执行查询，比对结果集（列、值、可选排序规则；NULL 语义）；按通过的 SQL 题目/结果/EXPLAIN 指标评分，禁止只做关键字/文本匹配冒充“执行通过”。证据保存 SQL 文本摘要、结果摘要、错误信息与执行报告（不要无必要保存敏感数据）。
- 失败路径：SQL 语法错误、结果不符、超时、只支持部分方言时给出真实原因；无法执行时 manual，不假自动。
- 如嵌入式数据库会引入新 Maven 依赖，必须在 README 列出并从真实 Maven 仓库解析；若无法到达则明确标注该项未完成，不允许偷偷用静态文本匹配代替。

### 5. 前端体验与证据

- 任务管理/任务详情显示任务类型；可创建/编辑类型；类型过滤可选但不能显示不兼容的保存成功。
- 提交详情显示当前类型、执行的检查/测试结果、失败原因和证据文件；Java 报告与 SQL 结果在现有证据卡片/详情中可读（无需复杂可视化，但不能只显示“成功”）。
- 学生继续只能看自己的提交；教师继续只能看授权班级/任务；导出/统计的权限和类型过滤不得扩大。`/api/health` 的 capability 要按实际可执行类型更新，不夸大。

## 验收与验证

1. 运行 `mvn -o -q test`，保留原 64 个测试并新增：类型推断/迁移、类型与 rubric 校验、Java surefire 通过/失败、SQL 结果匹配/超时/错误、无 profile 时 manual、旧任务/旧提交回归；所有测试通过。
2. `npm run build` 通过；`mvn -o -q -DskipTests package` 成功，jar 较新。
3. 实际验证三条链：WEB-101 fixture 不回归；JAVA-201 正确 fixture 有真实自动结果和失败 fixture 明确失败；DB-301 查询正确/错误各一对明确结果。记录真实命令和输出摘要。
4. 明确报告：新增/修改文件、新增依赖、运行前置条件（Maven/JDK/数据库）、已验证的测试数、尚未实现的自动类型/指标、已知限制（本地不可信执行、SQL 方言等）。
5. 不允许只在报告里说“已支持”；必须有代码、fixture、测试和真实 Runner 证据。

## 明确不做

跨类型统一评分之外的云托管、公司/Python/Go 等更多语言（除非已有极简实现和测试，否则不要宣称支持）、课程/班级管理、持久化队列、防作弊、真实 AI、01 的全套前端指标、部署。
