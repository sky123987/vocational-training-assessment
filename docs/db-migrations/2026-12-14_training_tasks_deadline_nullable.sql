-- 2026-12-14 兼容性迁移
-- 背景：Hibernate ddl-auto=update 不会修改已有列的 NOT NULL 约束。
-- 训练任务的截止时间允许为空（实体 TrainingTask.deadline nullable = true）。
ALTER TABLE training_tasks MODIFY COLUMN deadline DATETIME(6) NULL;