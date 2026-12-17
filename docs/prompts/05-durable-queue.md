# 给 CodeArts 的提示词｜05 持久化评测队列与失败恢复

> 在 01（真实 Runner）完成后执行。仓库为 `C:\Users\lx\Desktop\vocational_training_assessment`。开始前读取当前 `AsyncConfig`、`StartupEvaluationRecovery`、`SubmissionService`、`EvaluationEngine`、Runner/Mock、`application.yml`、`docker-compose.yml` 以及最近测试报告；以当前源码为准。

## 任务

把“提交后用线程池异步执行”的易失流程，升级为**提交不会丢、重复消息不会重复评、进程崩溃可恢复、永久失败可重试**的持久化评测队列。用本机已有 Redis 做投递层、用 MySQL 做事实源（job/lease/attempt），保留现有评分器与 `scoringAvailable` 口径。

初赛**不部署、不依赖云队列**；只使用本机 Docker Redis 和现有 MySQL。不要做 02 的额外任务类型、06 的防作弊、07 的教学管理、08 的 AI，也不要做 ECS/CCE/OBS。

## 当前基线与本机资源

- `backend/src/main/java/com/skillproof/config/AsyncConfig.java`：线程池 `evaluationExecutor`（core 2 / max 4 / queue 200 / CallerRuns）。
- `SubmissionService.create` 保存提交后直接调用 `evaluationEngine.evaluateAsync(submissionId)`；`RunnerEvaluationEngine` 带 `@Async("evaluationExecutor")`，`MockEvaluationEngine` 也通过该接口运行。
- `StartupEvaluationRecovery` 在启动时把 `RUNNING` 提交改为 `QUEUED` 并重新 `evaluateAsync`，既没有租约/重试计数，也会和原异步任务竞争；必须替换。
- `backend/pom.xml` 目前**没有** Redis 依赖；`application.yml` 的 `skillproof.redis.host` 默认空，`port=6379`。本机已启动 Redis：容器 `skillproof-redis`，地址 `127.0.0.1:6379`，命令 `docker compose up -d`，有持久化卷；`docker-compose.yml` 在项目根目录。
- 当前 64 个后端测试通过、前端 build 通过；无运行中的后端/前端。MySQL 9.7 在 3306，库名 `skillproof`；请勿清空现有 21 个任务、提交、证据和审计数据。

## 必须实现

### 1. 持久化 Job 事实表

新增 `evaluation_jobs`（实体名可自定，字段语义必须覆盖）：

- `id`、`submission_id`（一个提交同一时间的活动任务唯一，历史尝试可记在 job；至少不能并发跑两个活动 job）；
- `status`：`QUEUED`、`RUNNING`、`RETRY`、`SUCCEEDED`、`FAILED`、`CANCELLED` 之一；
- `attempt_count`、`max_attempts`、`next_run_at`、`lease_until`、`worker_id`、`last_error`（截断/脱敏）、`created_at`、`updated_at`、`finished_at`。
- 提交创建（事务内）必须同时创建/复用 job；事务提交后才可发 Redis 消息；**Redis 只是投递与唤醒，MySQL 状态是最终事实**。
- 旧记录迁移：启动时对已有 `QUEUED`/`RUNNING` 提交补建缺失 job；已有 `SCORED`/`FAILED` 的旧提交不自动重跑，除非教师主动重试。

### 2. Redis Streams 投递与消费者组

- 使用 `spring-boot-starter-data-redis`/`StringRedisTemplate`（或等效官方客户端）；Stream key 如 `skillproof:evaluation:stream`，消费者组如 `skillproof-evaluation-workers`。
- 事件内容只放 job/submission id、事件类型、attempt/时间等最小标识；不要发送密钥、仓库凭据或大 payload。
- 发布失败时不能回滚已保存的提交/job；由数据库 outbox/定时扫描 `QUEUED`/到期 `RETRY` 的 job 补发。重复发布同一 job 必须安全。
- Worker 用 `XREADGROUP` 读取、成功后 `XACK`；启动/周期用 `XAUTOCLAIM` 接管空闲 pending（阈值可配置）；消息格式错误要记录并丢弃/进死信，不得无限阻塞。
- 处理消息前先“认领”MySQL job：用条件更新/乐观锁把 `QUEUED`/到期的 `RUNNING` 或 `RETRY` 变成 `RUNNING` 并写入租约，防止两个 worker 同评一个 job；租约过期后允许接管。
- **单进程本地 worker 也要有**；不要只写一个“理论上分布式”的 Redis 包装而没有可运行消费者。允许用定时调度器（`@Scheduled`）轮询/补发，但要有优雅启动/停止，不能在应用关闭时把正在写成绩的 job 标成功。

### 3. 租约、重试与崩溃恢复

- `max_attempts` 默认 3（可配置）。可重试：Runner 超时/进程异常/临时 IO、临时 Redis 不可用（发布失败不影响 DB job）；不可重试：fixture 不存在、非法仓库/URL、明确输入错误等，直接 `FAILED` 并保留原因。
- 失败重试采用指数退避并加可控抖动（例如 2s、10s、30s；配置化），写 `next_run_at`；Worker 只在到期后重新执行，不能占着线程 sleep。
- 每次失败写真实 `last_error`（脱敏、截断）、尝试次数、错误类别与时间；最终失败时同步提交为 `FAILED`（或者明确标记可重试，不显示假成绩/假完成）。
- 应用重启：不再使用 `StartupEvaluationRecovery` 的无脑重置；先接管过期 RUNNING 的 job，再补发 DB 里未完成的 QUEUED/RETRY，已 `SUCCEEDED`/`FAILED` 的不碰。`@Async` 的 `evaluateAsync` 不得再作为提交入口直接调用；Runner/Mock 须提供可被 worker 同步调用、可测试的评测方法（若保留兼容方法，必须委托给队列）。
- 重试/重评：增加教师端 `POST /api/submissions/{id}/retry`（或等效），仅对有权限的教师/ADMIN，允许对 `FAILED` 或按规则对未完成 job 重试；禁止对已 `SCORED` 的提交进行“悄悄覆盖”，如允许重评须明确审批/审计和旧结果保留。每次重试递增 attempt、写审计。
- 重复执行同一提交要清理或版本化旧 `evidence_artifacts`/旧 `score_items` 避免重复 artifact/半新半旧；用事务和证据清单校验，评分快照仍取提交当时的 `rubricSnapshot`，不能读最新 rubric。

### 4. 配置、健康检查与开发运行

- `application.yml`：`skillproof.redis.host=${REDIS_HOST:127.0.0.1}`、port、可选密码/超时；队列开关/模式（`QUEUE_MODE=redis|memory`）与 worker 并发/租约/重试参数；**不要把真实密码写进仓库**。可用根目录 `docker-compose.yml` 启动 Redis，README 写清楚。
- 本地默认应能连上 `127.0.0.1:6379`（已启动）；若用户没启动 Redis，报错要清楚，不能静默丢任务。`memory` 模式仅用于测试/无 Redis 开发，必须显著标注且不被当作生产持久队列；测试可切换到 memory 或将 Redis 作为可选集成测试，不能要求 Docker Hub 下载。
- `/api/health` 在不泄露秘密的前提下报告队列模式、worker 是否存活、队列/待处理/失败大致计数（若 Redis 不健康要如实显示 degraded，不能仍显示 RUNNING 正常）。
- 前端：提交状态 `QUEUED`/`RUNNING`/`FAILED` 及尝试次数、失败原因可见；教师有权重试时显示按钮；无权限 403 并有审计；不显示虚假“评测中”或把失败当 0 分。
- README：启动 Redis、启动后端/worker、配置项、重试策略、如何用真实 Redis验证；保留原有 `verify-runner.ps1` 并更新为走队列（或新增等效脚本），脚本要等终态、清理自己创建的 job/记录/端口、失败非零退出。

## 验收与验证（必须实际运行并报告输出）

1. `mvn -o -q test` 全过；至少新增：提交事务只建一个 job、重复发布/重复消费不重复评、lease 条件更新防双跑、超时/崩溃恢复、指数重试与 max attempts、永久失败不重试、教师 retry 权限/审计、已 SCORED 不被默认重跑、Redis 不可用时提交仍保存且可补发、旧 rubricSnapshot 不重算、memory 模式仅测试。
2. `npm run build`；`mvn -o -q -DskipTests package`，jar 晚于所有改动源文件。
3. 真实 Redis 验收：`docker compose up -d` 后启动新 jar，提交 fixture → 最终 SCORED/FAILED，状态/证据/日志一致；验证 worker 重启或租约过期后可恢复；清理测试数据/端口。
4. 如环境没有 Redis 或某测试无法执行，诚实说明哪一项未验证、为什么；不要仅在 README 写“完成”。

## 明确不做

Redis 之外的云消息队列、Kafka/RabbitMQ、Kubernetes/多机部署、ECS/CCE、云数据库；Java/SQL 类型；过程性事件/防作弊；教学管理；真实 AI；不修改 01 已有评分口径和现有功能范围以外的业务。
