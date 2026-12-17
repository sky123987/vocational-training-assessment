# SkillProof 初赛迭代提示词与本地配置

这组提示词对应 2026-12-15 确定的六项功能。**这些提示词尚未由 CodeArts 执行，当前代码仍是执行前的状态**；不要再额外加入云部署或初赛不需要的厂商服务。

## 提示词清单与建议顺序

| 顺序 | 提示词 | 解决的问题 | 主要依赖 |
|---:|---|---|---|
| 01 | [01-runner-real-scoring.md](01-runner-real-scoring.md) | 把 Runner 从“只有 README 自动分”升级为真实构建、截图、SSIM、功能、ESLint、Lighthouse、axe 等可复核自动评分；没执行或失败只能记人工 | 当前 Runner、fixture、Redis 队列（05 后接入） |
| 02 | [02-task-types.md](02-task-types.md) | 支持 Web 静态、Web 全栈（Vue + Spring Boot + 数据库/API 测试）、Java/Maven JUnit、SQL 实训；保留旧任务兼容与 WEB-101 旧行为 | 01；SQL 的隔离环境 |
| 05 | [05-durable-queue.md](05-durable-queue.md) | 用 MySQL 事实表、outbox、Redis Streams、消费者租约与心跳、重试/死信、启动恢复取代内存异步；教师能重试 | 01/02 的评测入口；Redis |
| 06 | [06-process-evidence-anticheat.md](06-process-evidence-anticheat.md) | 持久化过程事件、证据快照、SHA-256、风险信号、教师处置审计；失败也留证、Mock/证据缺失不能冒充真实 | 05；Runner/AI 的结论与证据 |
| 07 | [07-teaching-management.md](07-teaching-management.md) | 课程、行政班、任务多班发布、教师任课范围、名册 CSV 导入、学生待办、站内通知、导出与统一权限 | 已有认证/任务/提交/统计；与 05 可并行 |
| 08 | [08-ai-review-real-model.md](08-ai-review-real-model.md) | 真实 OpenAI 兼容模型调用、严格配置/超时/有限重试/输出校验、失败不静默伪装模板、教师生成审批与学生可见边界 | 当前 AI 草稿/审批/指纹；真实 API Key 由用户提供 |

建议一次只把**一份**提示词交给 CodeArts，完成后审查变更、跑测试再进入下一份。推荐 `01 → 02 → 05 → 06 → 07 → 08`；07 与 05/06 无强依赖，可按时间穿插。每份文件开头都有“执行前先读哪些文件”和“明确不做”，请连同其中所有验收要求一起发送；如与现有代码不同，让 CodeArts 先报告差异再改，不要重做已完成功能或伪造结果。

## 本地依赖配置（已直接配置/验证的部分）

截至 2026-12-15：

- **Redis（为 05 准备）**：Docker Desktop 曾停止，已重新启动；`docker compose up -d` 后 `skillproof-redis` 容器在 `127.0.0.1:6379` 运行，`docker exec skillproof-redis redis-cli ping` 返回 `PONG`。镜像默认使用 `docker.m.daocloud.io/library/redis:7-alpine`（Docker Hub 网络不可达时仍可拉取）；根目录已有 [`docker-compose.yml`](../../docker-compose.yml)，数据保存在 `skillproof-redis-data` 卷。Redis 是 05 队列的实现依赖，当前代码尚未使用它。
- **后端配置**：`backend/src/main/resources/application.yml` 的 `skillproof.redis.host` 已从空值改为默认 `${REDIS_HOST:127.0.0.1}`；端口仍 `${REDIS_PORT:6379}`。`docker compose up -d` 需在项目根目录执行。
- **Playwright（为 01 的浏览器功能证据准备）**：`frontend/package.json` 已加入 `playwright` devDependency（`^1.66.0`），通过 `PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD=1 npm install --no-audit --no-fund` 安装，未下载 Chromium（约 200MB）；已用本机 Edge `C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe` 验证 `chromium.launch(executablePath=...)` 可以打开页面并读取 DOM。无头浏览器优先使用系统 Edge；部署到其他机器时需设置/确保可用浏览器路径，见提示词 01。不要假设 `frontend` 的 node_modules 会被打进 Spring Boot jar。
- **MySQL**：本机已有 MySQL 9.7 在 `127.0.0.1:3306`，`skillproof` 数据库可连（默认 `root/123456` 是仓库当前本地开发配置，不是生产密钥）。01/02/05/06/07 都需要数据库结构迁移，执行前备份或至少确认迁移脚本会在启动时安全、幂等地执行；不要在真实成绩库上直接试验。
- **Java/Maven/Node**：本机 Maven 3.8.6、Node v24.21.0、JDK 25 可用于现有 `mvn -o ...` 与 `npm run build`；初赛不部署，不需要 ECS/CCE/OBS/CodeArts 云资源。

### 本地启动后端（PowerShell 示例）

默认 `APP_ENV=prod` 会要求生产强配置；本地演示必须显式设置开发环境，且真实 Runner 不能保持默认 mock：

```powershell
cd C:\Users\lx\Desktop\vocational_training_assessment\backend
$env:APP_ENV = 'dev'
$env:ENGINE_MODE = 'runner'
$env:REDIS_HOST = '127.0.0.1'
# 可选：指定浏览器和模型（AI Key 只在当前环境，不写入仓库）
# $env:CHROME_PATH = 'C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe'
mvn -o -q spring-boot:run
```

前端：`cd C:\Users\lx\Desktop\vocational_training_assessment\frontend; npm run dev`（Vite 默认 5173；CORS 默认允许 5173）。

## 尚不能由助手配置的项：真实 AI 模型

已具备 `AI_REVIEW_ENABLED` / `AI_REVIEW_BASE_URL` / `AI_REVIEW_API_KEY` / `AI_REVIEW_MODEL` / `AI_REVIEW_TIMEOUT_SECONDS` 的配置位，但**本机没有可用的真实 OpenAI 兼容凭据**，不能凭空生成真实复盘，也不应拿其他应用的凭据。请提供：

1. 使用的供应商/兼容接口的 **Base URL**（示例占位：`https://<your-provider>/v1`，具体是否带 `/v1` 以该厂商 Chat Completions 文档为准）；
2. **模型名**（如供应商指定的 model id）；
3. **`AI_REVIEW_API_KEY`**：请不要直接发在聊天里。建议在本机 PowerShell 设置，或把它放到不提交的环境/密钥中；设置后告诉我“已设置”，我再做一次真实调用验收。若你愿意把 Key 用于本机临时验证，也请明确授权，并且不要写入仓库或日志。

设置示例（只作用于当前 PowerShell 会话；实际 base/model 按你的供应商替换）：

```powershell
$env:APP_ENV = 'dev'
$env:AI_REVIEW_ENABLED = 'true'
$env:AI_REVIEW_BASE_URL = 'https://<your-provider>/v1'
$env:AI_REVIEW_MODEL = '<model-id>'
$env:AI_REVIEW_API_KEY = '<your-key>'
```

在提示词 08 执行前，`AiReviewService` 在真实模型调用失败时仍会自动回退模板；08 会改成默认明确失败、只有显式开关/模板模式才展示 `TEMPLATE`。因此现在若不执行 08，不能用“已配置”来判断复盘一定是真实模型；请以响应里的 `source`/model 和 UI 标注为准。执行 08 并配置后，预期真实模式返回 `source=MODEL`，失败则给出可操作错误，不静默返回模板。
