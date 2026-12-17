# 给 CodeArts 的提示词｜06 过程性证据与防作弊

> 在 05（持久化队列）完成后执行；若 01/05 尚未完成，本任务仍可先做无队列版本，但不得伪造尚未存在的 job/attempt 信息。仓库为 `C:\Users\lx\Desktop\vocational_training_assessment`；执行前先读当前源码、现有 `evidence_artifacts`、`audit_log`、复核/改分记录、提交详情页与测试。

## 任务

在现有“结果证据”（截图、日志、报告、评分项）之上，补上**可审计的过程时间线和证据完整性/风险信号**，让教师能解释“这份成绩如何形成、证据是否完整、哪些地方值得复核”。防作弊只做基于真实证据和可验证数据的最小信号，**不做摄像头/录屏/键盘记录，也不宣称识别 AI 生成、语义抄袭或所有作弊行为**。

本任务与 01 的真实评分、05 的队列互补；不改评分公式，不自动扣分/自动判作弊，不做 02 的其他任务类型、07 教学管理、08 AI 模型或云部署。

## 当前基线

- `evidence_artifacts` 有 `submission_id`、`type`、`file_name`、`storage_key`、`content_type`、`size_bytes`、`sha256`、`created_at`；证据接口为鉴权读取。Runner 已保存截图、build.log、console.log、test-report.txt 等，具体以当前代码为准。
- `Submission` 有 submittedAt/evaluatedAt/reviewedAt、reviewer_id、`review_comment`、`rubric_snapshot`、`rubric_version`、`superseded`、`submitted_late`；`SubmissionService` 保存逐项分、复核历史、改分日志；`AuditLog` 记录访问/管理操作。
- 认证/RBAC 与 `AccessScopeService` 已覆盖学生/教师范围；`GET /api/audit` 教师可查审计，前端已有审计页。不要把内部审计细节直接泄露给学生或越权用户。
- 当前没有 `process_events`、`risk_signals` 表；旧提交只有结果证据和少量时间戳。前端没有过程时间线/风险面板。
- 64 后端测试、前端构建通过；不要破坏现有数据。

## 必须实现

### 1. 追加式过程事件（Process Evidence）

新增 `process_events` 表（或等效持久化）：

- 字段至少：id、submission_id、job_id（可空）、attempt（可空）、event_type、source（SYSTEM/STUDENT/TEACHER/AI/REVIEWER 等）、severity（INFO/WARN/ERROR）、occurred_at、actor_user_id（可空）、payload_json（**已脱敏**）、artifact_id（可空）、dedupe_key（唯一约束，保证重复处理不会写重复事件）。
- 至少支持这些真实事件（按实际执行链路记录，不能只写“开始/完成”两条假数据）：
  - 提交：`SUBMITTED`（含 rubricVersion、任务 code、是否补交/是否 supersede 摘要）；
  - 队列/评测：`JOB_QUEUED`、`JOB_STARTED`、`JOB_RETRY_SCHEDULED`、`JOB_FAILED`、`REPO_FETCHED`、`BUILD_STARTED`、`BUILD_FINISHED`（成功/失败）、`TEST_FINISHED`（如有）、`ARTIFACT_SAVED`（type/fileName/sha256 摘要）、`EVALUATION_COMPLETED`；
  - 人工/AI：`REVIEWED`、`SCORE_ADJUSTED`、`AI_REVIEW_GENERATED`、`AI_REVIEW_APPROVED`（仅在对应真实功能存在时记录；未实现则不造假）。
- 写事件必须带所属提交，遵守访问权限；事件是**追加式**，不提供学生删除/修改接口。payload 不记录密码、JWT、API Key、仓库凭据或大段源代码/日志；只存必要的摘要、ID、hash、数量、错误类别。
- 失败/回滚：评测失败、Runner 异常、审批失败也要留下真实 `JOB_FAILED`/`EVALUATION_FAILED` 等事件。用独立事务/事件服务确保失败记录不会因为主评分事务回滚一起丢失，但要避免重复事件（dedupe_key）。
- 旧提交兼容：启动时可为旧数据生成一条标记为 `BACKFILLED` 的摘要事件（按已知 submittedAt/evaluatedAt/artifacts 推导），必须明确“这是迁移推断，不是原始执行日志”，且幂等；不要把补造的旧事件伪装成真实过程。

### 2. 过程与风险 API

- 新增教师/学生可读的过程接口，如 `GET /api/submissions/{id}/process`，返回按 occurred_at/id 排序的事件、证据清单摘要（artifact id/type/name/sha256/size）与当前风险信号摘要。访问规则复用 `AccessScopeService`：学生只看自己的且非 DRAFT 的可见提交；教师只在授权任务/班级范围；ADMIN 按现有规则；不扩大访问范围。
- 新增风险信号持久化/计算（`risk_signals` 表或等价）：至少包含 id、submission_id、rule_code、severity（INFO/WARN/HIGH）、message、evidence_json/refs、status（OPEN/DISMISSED/CONFIRMED）、reviewed_by、reviewed_at、review_note、created_at。学生可读自己的证据完整性/流程状态，但内部规则细节或教师处置只给教师；具体以权限测试为准。
- 教师可对信号执行“忽略/确认/加备注”，必须记录审计和操作者；学生不可修改。不要把风险信号自动变成改分或取消资格。

### 3. 必须落地的真实信号（至少这 5 类，并说明阈值）

1. **证据内容与 sha256 不一致**：读取证据时重算 sha256 与数据库不一致，或文件缺失/为空（真实可复现）。不要仅凭数据库旧字段判断。
2. **自动评分项缺少对应证据**：状态为 AUTO_EVALUATED/真实自动，但该项没有可关联的 artifact/report/日志；或 `scoreAvailable=true` 但没有任何真实自动证据。排除合法的 README 自动项（按 01 口径），并写测试证明不误报 fixture。
3. **Mock/演示数据与真实 Runner 证据混用**：同一提交既存在 `mockData`/模拟来源，又存在真实 Runner artifact，或标记为 SCORED 但只存在模板/mock 来源且没有真实自动项；标为需复核，不把正常人工评分误报。
4. **跨学生重复仓库/提交快照**：同一规范化 repo URL + commitId 出现在不同学生的提交中（尤其同一任务），或同一源码快照 hash 重复；给出涉及提交/学生的摘要，不公开敏感信息；同一学生重复提交不算此信号。不要实现没有数据支撑的语义抄袭率/AI 率。
5. **评分与证据/时间线不一致**：`totalScore` 与自动项之和超出容差、自动项分值为满分但无执行证据、事件/证据/评测完成时间倒序（明显早于提交），或 `SCORED` 无评测完成事件；区分旧数据迁移与真实异常，历史遗留可标 INFO。
- 可选：`evidenceCount` 与实际 artifact 数不一致、`FAILED` 但有总分等。每条规则必须可解释、可测试、有阈值常量，不把“成绩低/修改过分数/使用补交”当作作弊。
- 明确记录限制：本系统只能保证证据完整性和可复核性；无法仅凭仓库内容证明独立完成；教师最终裁定。

### 4. 前端体验

- 提交详情新增“过程时间线”区域：按时间展示事件图标/类型/来源/时间/简短摘要；可折叠查看 JSON/关联证据；显示 BACKFILLED 标识（若有）。移动端可用，不破坏现有评分项、证据卡片、复核区和 AI 复盘区。
- 教师可见“风险信号”面板：severity/规则说明/涉及证据/状态；可忽略/确认并填写备注，确认/忽略后刷新状态且写审计。学生只看到自己有权的流程/证据完整性提示，不看到内部其他学生信息或教师备注。
- 证据卡片显示真实完整性状态（正常/缺失/哈希不一致）与 sha256 短值；读取失败给出明确中文错误。不要用颜色/文案暗示未经证实的作弊结论。
- 列表/复核页如需风险标记，只显示教师可见的 WARN/HIGH 数量；无权限用户不泄露。

### 5. README 与验证

- 更新 README：事件模型、权限、信号规则/阈值、如何从旧数据迁移、限制与隐私原则，以及运行/测试命令。
- 新增后端测试（至少）：事件追加/排序/dedupe、失败事件持久化、学生/教师访问控制（越权 403 且审计）、每条风险规则正/负例、哈希篡改检测、旧数据 backfill 幂等、信号处置审计、Mock 不误报正常人工/真实 fixture、无自动证据识别。现有测试全部通过。
- 用实际 fixture/提交验证：正常 Runner 提交不因 README/人工项产生假风险；故意改一个 artifact 数据库哈希或删除 artifact 文件能产生 `ARTIFACT_HASH_MISMATCH`；自动项缺证据能报对应信号；教师处置成功写审计。
- 前端 `npm run build` 通过并实际打开提交详情确认时间线/风险面板；清理测试数据或明确保留原因。
- 报告：改动文件、表/API、规则与阈值、真实测试输出、已知限制。禁止只改文档或只加规则字符串而无实际数据来源。

## 明确不做

摄像头/录屏/键鼠监控、人脸/注意力检测、网络行为监控、AI 生成率/语义抄袭模型、自动惩罚/自动判作弊、跨课程大数据风控、云上传、ECS/CCE/OBS/CodeArts 对接；不做 02/07/08；不改变评分公式。
