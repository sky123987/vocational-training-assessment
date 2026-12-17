# 功能升级说明（任务生命周期 / 复核治理 / 统计与分页 / 可信评分与 AI 复盘）

## 1. 任务生命周期

状态：`DRAFT（草稿） → PUBLISHED（进行中） → CLOSED（已截止） → ARCHIVED（已归档）`，支持重开（CLOSED→PUBLISHED）与转草稿。

- 创建任务默认草稿，教师可选择「保存草稿」或「创建并发布」。
- `POST /api/tasks/{id}/status`（action: PUBLISH/CLOSE/ARCHIVE/DRAFT）控制状态；非法流转返回 400。
- `POST /api/tasks/{id}/deadline` 延长/修改截止，已截止任务延到未来会自动恢复为进行中。
- `POST /api/tasks/{id}/late-submission` 教师单独开启/关闭补交。
- `PUT /api/tasks/{id}` 编辑标题/说明/截止/满分/目标班级/rubric。

任务归属：`ownerTeacherId` + `targetClasses`；教师 `managedClasses` 记录任课班级。

## 2. 提交校验与重复提交

- 仅 `PUBLISHED` 且未过截止的任务可提交；`DRAFT/ARCHIVED/CLOSED/已过期` 禁止（返回 400）。
- 截止后若任务开启补交，则允许提交并标记 `submittedLate=true`。
- 同一学生同一任务允许多次提交，历史保留；新提交创建时把旧的置 `superseded=true`，**统计与成绩以最后一次为准**。
- 提交绑定提交时的 `rubricVersion` 与 `rubricSnapshot`（历史口径可回溯）。

## 3. 复核权限（任课/班级范围）

教师仅可复核：`任务 ownerTeacherId == 本人`，或任务的 `targetClasses` 与本人 `managedClasses` 有交集；ADMIN 不受限。否则 403 且写入 ACCESS_DENIED 审计。

## 4. 评分历史与 diff

- `score_items.ai_score / ai_comment` 保留 AI 原始分与评语；`score / comment` 为教师最终值。
- 详情返回逐项 `aiScore → score` 与 `scoreDiff`、维度 `aiScore → score`。
- `review_records`：每次复核一条（复核人、最终分、意见、时间）。
- `score_revision_logs`：每项改动一条（谁、何时、哪项、旧分→新分、原因）。
- 复核请求 `adjustments[{itemId,score,comment,reason}]` 支持逐项原因。

## 5. 导出

`GET /api/export/submissions?taskId=&className=&status=`（教师）导出 CSV（UTF-8 BOM，Excel 可直接打开），列含任务、学生/学号/班级、提交时间、状态、AI 初评/教师终评、**评分细项数、证据文件数**、复核信息、补交/最新标记。

> 口径说明：`评分细项数` = 评分项（score_items）数量；`证据文件数` = 证据产物（evidence_artifacts）数量。二者与提交详情页、API 字段（`evidenceCount` / `artifactCount`）保持一致。

## 6. 统计洞察

`GET /api/analytics/overview`（教师）：分数分布、通过率、优秀率、平均分、维度薄弱点排行、教师复核工作量、班级对比。
`GET /api/analytics/growth`（学生）/ `GET /api/analytics/growth/{studentId}`（教师）：个人成长趋势。

## 7. 提交列表分页与组合筛选

`GET /api/submissions?page=&size=10&sort=submittedAt,desc&keyword=&status=&taskId=&className=` 返回 `{content,page,size,totalElements,totalPages}`；学生自动限定本人。前端提供分页、排序、状态/任务/班级/关键词组合筛选；默认只统计「最终提交」，历史提交由 `history` 关联返回。

## 8. 聚合查询

任务统计使用 `aggregateByTask`（按任务去重学生数/均分）、分数统计/分布、维度达成率、复核工作量均为聚合查询，避免逐任务全量加载。

## 9. 健康检查与引擎能力

`GET /api/health` 返回 `status=ok`、`engineMode`（`mock` / `runner`）、`mode`，以及 `capabilities`（真实能力列表；mock 模式返回空数组）。前端总览页与登录页据此动态展示「Mock 评测引擎 / 真实 Runner 运行中 / 评测服务运行中」，能力描述按 `capabilities` 展示，缺省使用中性文案「多维证据」，不再把 SSIM/Playwright/Lighthouse 作为固定已执行宣传语。

## 10. rubric metric 对齐与「待人工评分」

- 评测项新增 `evaluationStatus`（`AUTO_EVALUATED` / `MANUAL_REQUIRED`）与 `evaluationReason`。旧数据默认视为 `AUTO_EVALUATED`。
- 真实 Runner 仅对实际具备的能力（构建、预览、三视口截图、README 检查、搜索/购物车/空态检测等）给出自动评分；对 `Manual`、`Review`、未知 metric、以及当前 Runner 未实现的指标（如 ESLint、Lighthouse、axe、JUnit 等）标记 `MANUAL_REQUIRED`，**不再静默记 0 分**。
- 自动检查确实失败（如未检测到搜索交互）仍记 0 分，但状态为 `AUTO_EVALUATED` 并在证据/评语中说明，与「未执行」区分。
- 待人工评分项 `evaluationStatus=MANUAL_REQUIRED`；因 `score_items.score` 为非空列，`score` 以 0 占位（保留数值字段兼容），但**不计入 AI 总分**，详情页与教师复核区显示「待人工评分」徽标与原因（不显示为 0 分）；教师复核可直接为这些项目打分，最终成绩仍以教师为准。
- RubricEditor 的 metric 输入改为「已有 metric 选项 + 自定义值」（datalist），不强制限制历史数据，校验规则与后端一致。

## 11. AI 复盘（可审核建议，不改分数）

- 新增 `ai_reviews` 表：`submissionId、status(DRAFT/APPROVED)、model、promptVersion、contentJson、createdAt、approvedBy、approvedAt`。
- 新增可替换 AI 客户端 `AiReviewClient`：真实实现为 OpenAI 兼容（适配 ModelEngine / ModelArts），无配置时自动回退本地模板。
- 配置项（环境变量）：`AI_REVIEW_ENABLED`、`AI_REVIEW_BASE_URL`、`AI_REVIEW_API_KEY`、`AI_REVIEW_MODEL`、`AI_REVIEW_TIMEOUT_SECONDS`。未启用或缺少 API Key 时走模板回退，不启动失败，前端标注「模板回退」。
- 输入：rubric 观测点、逐项评分、真实证据摘要（截图文件名、build.log 截断片段、测试报告摘要），日志做长度上限，避免超大 Prompt。
- 输出 JSON：`summary`、`strengths[]`、`weaknesses[]`、`nextSteps[]`、`confidence`；strengths/weaknesses 每点通过 `ref` 引用真实证据文件名或评分项 code，AI 不得编造。
- 接口（教师/管理员）：
  - `POST /api/submissions/{id}/ai-review` 生成或重新生成复盘草稿；
  - `POST /api/submissions/{id}/ai-review/approve` 审核通过。
  - `GET /api/submissions/{id}` 返回 `aiReview` 字段：教师可见草稿，学生仅在审批通过后可见。
- 约束：AI 复盘**不修改** `score` / `finalScore` / 通过状态；日志不打印 API Key、Authorization 与完整 Prompt。
## 12. 本轮安全与可信修复

- **Runner metric 语义**：先判 metric 再按 code 分发；Manual / Review / 未知与未真实实现的 SSIM / Playwright / Static Analysis / ESLint / Lighthouse / axe 一律 `MANUAL_REQUIRED`，保留构建/截图证据供人工评分；`/api/health` 增加 `runnerEnabled`，capabilities 改为「构建产物关键字检查」等真实描述。
- **repoUrl 安全**：新增配置 `skillproof.runner.allow-local-file`（默认 false）、`skillproof.runner.allowed-local-roots`；SubmissionService 与 Runner 双重校验，默认拒绝 `file://`、绝对路径与网络共享（UNC），白名单内本地目录需显式开启；日志脱敏。
- **AI 复盘可信化**：仅 `SCORED / REVIEWED` 可生成/审批；记录评分指纹（rubricVersion + 总分 + 逐项分），教师复核改分后旧复盘过期、学生不可见、教师提示重新生成/审批；输出结构校验（ref 必须来自证据文件名或评分项 code），解析/校验/调用失败统一回退模板并标注 `fallbackReason`；模型调用移出数据库事务。
- **code 全局唯一**：`RubricValidator` 与前端 `utils/rubric.js` 校验观测点 code 在整份 rubric 内唯一；AI 内部 metric 映射改用 `dimensionCode::itemCode`（兼容历史 itemCode）。
- **前端**：SubmissionsView 筛选/排序写回 URL（`router.replace`，刷新保持，非法参数忽略）；提交详情按状态禁用生成、展示过期与来源；首页「评测中」仅统计 RUNNING 与跳转一致。
- **测试**：`mvn -o test` 实际执行 19 个单元测试（Manual/未知→待人工、repoUrl 白名单、AI 引用/解析、评分指纹过期、code 全局唯一）。
## 13. 评分口径与 README 指标补充

- **Mock 演示标识**：Mock 模式证据统一 `[模拟演示数据]` 前缀，summary 明确「Mock 模拟评测，非真实检测」，移除所有“真实 SSIM/Playwright/JUnit/SQL 执行”表述；前端详情/列表/CSV 标注 Mock 数据来源。
- **评分可用性**：新增 `autoScoredCount`、`manualRequiredCount`、`scoreAvailable`、`mockData`；全人工提交 `totalScore` 为 null、摘要「0 项自动评分，N 项待人工评分」，前端显示「— / 待人工评分」；Dashboard 统计只计入有自动分或教师终评的**真实**提交，并整条排除任意含 Mock 评分项的提交（即使教师已终评）。
- **真实 README 检查**：`readme` 为可自动化 metric（WEB-101 模板 metric=`README`）；Runner 实际读取工作区 README，校验非空与运行/安装说明，证据记录文件名、字符数、是否包含运行说明；其余指标仍 `MANUAL_REQUIRED`。
- **AI 边界**：null 指纹历史记录在评分变化后判过期；confidence 严格校验（缺失/非数字/越界回退模板）；nextSteps 为字符串数组且数量/长度受限；source 由服务端决定。
- **前端**：证据 objectURL 在重新加载与卸载时释放；筛选 query 合并保留其他参数；「评测中」仅 RUNNING 并提示排队数量。