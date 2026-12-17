# P0 迭代说明（本轮）

## P0-2 任务/班级访问范围（已完成）

集中封装 `AccessScopeService`：

- 学生：仅 `PUBLISHED` 且 `targetClasses` 为空或包含本人班级的任务可见、可提交。
- 教师：任务负责人本人，或 `targetClasses` 与 `managedClasses` 有交集；ADMIN 不受限。
- 应用点：任务列表/详情、提交创建/列表/详情/复核、导出、统计、学生成长。
- 越权访问返回 403 并写入 `ACCESS_DENIED` 审计。
- 提交列表按教师可见任务 ID 在数据库层过滤（`SubmissionRepository.search` 的 `taskIds` 参数）。
- 种子数据启动时会规范化 6 名学生的班级，保证与任务目标班级一致。

## P0-3 自定义 rubric（后端完成）

- 新增 `RubricValidator`：维度权重合计 100、每维度观测点分值合计等于权重、编码唯一、无空值。
- 创建/编辑任务时校验 `rubricJson`，非法返回 400（中文原因）。
- 修改 rubric 自动递增 `rubricVersion`；提交仍使用 `rubricSnapshot`，历史口径不变。
- `POST/PUT /api/tasks` 已支持任意 `rubricJson`。

> 前端可视化 rubric 编辑器尚未实现（当前仍可一键选择三套模板；可直接通过 `rubricJson` 提交自定义 rubric）。

## P0-4 审计（已完成）

- 前端新增教师「审计日志」页：`/audit`，支持 action/result 筛选、分页、detailJson 格式化。
- 任务写操作补齐审计：创建、编辑、发布/状态变更、截止、补交开关；复核、越权继续记录。
- 敏感信息沿用既有脱敏规则。

## P0-1 真实 Runner（未完成）

架构未落地。当前仍为 `MockEvaluationEngine`，`/api/health` 返回 mock 模式。

阻塞原因：演示提交的 `repoUrl` 为示例域名，无可克隆真实仓库；环境未安装 Playwright 浏览器。真实 Runner 需要可访问仓库与浏览器运行时，且需证据存储接口与文件表。

## 兼容性迁移

旧库 `training_tasks.deadline/description` 为 NOT NULL，与实体不一致。新增 `SchemaCompatibilityMigration` 在启动时幂等检查并改为可空；同时提供 `docs/db-migrations/2026-12-14_training_tasks_deadline_nullable.sql`。

## 已实测

- 学生可见范围：软件2301 学生见 WEB/JAVA；大数据2301 学生见 DB。
- 越权提交 403；教师跨任务查看 DB 提交 403。
- 非法 rubric 400（含原因）；合法自定义 rubric 创建 201（v1）、编辑后 v2。
- 审计记录含 ACCESS/DENIED、TASK UPDATE/CREATE/PUBLISH、REVIEW、LOGIN。
- `mvn package`、`npm run build` 通过。