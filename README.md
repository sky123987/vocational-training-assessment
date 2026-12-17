# SkillProof · 实训智评

面向职业院校计算机类实训的**证据化智能评分平台**。学生提交代码仓库后，系统采集页面截图、DOM、测试结果、代码与工程数据，按 rubric 生成 AI 初评；教师逐项复核后写入最终成绩。

> 核心不是普通 OJ：**过程性评价 + 证据可回溯 + 教师终审**。本仓库为本地可运行 MVP，并已为华为云（RDS / Redis / OBS / CCE / ModelArts / CodeArts）预留环境变量与接口扩展点。

---

## 一、技术栈

| 层 | 选型 |
| --- | --- |
| 后端 | Java 21（实测用 JDK 25 以 `--release 21` 编译）、Spring Boot 4.1.2、Spring Web MVC、Spring Data JPA、Spring Security 7、MySQL 9.7 |
| 认证 | 自研 JWT（HS256，签发/校验服务端完成，零第三方 JWT 依赖）+ BCrypt 密码哈希 |
| 前端 | Vue 3.5.47、Vue Router 5.6.1、Vite 8.4.2、Axios（JavaScript，非 TS） |
| 构建 | Maven 3.8+、Node 20+（实测 Node 24） |

> 说明：Spring Boot 4 默认使用 **Jackson 3**（`tools.jackson`）进行 JSON 序列化，代码已适配；未引入任何在线 CDN、外部图片或付费 API，图标全部为内联 SVG。

---

## 二、目录结构

```
vocational_training_assessment/
├── backend/                         # Spring Boot 后端 (端口 8081)
│   ├── pom.xml
│   ├── e2e.sh                       # curl 端到端验证脚本(可复现)
│   └── src/main/java/com/skillproof/
│       ├── SkillProofApplication.java
│       ├── config/                  # AsyncConfig / DataSeeder / StartupEvaluationRecovery
│       ├── domain/                  # Student/Teacher/User/TrainingTask/Submission/ScoreItem/EvidenceArtifact/AiReview + 枚举
│       ├── repo/                    # JPA Repository（含 EvidenceArtifact / AiReview）
│       ├── security/                # JwtService/JwtAuthenticationFilter/SecurityConfig/401/403 处理
│       ├── service/                 # Auth/Task/Submission/Dashboard/Export/AiReview + rubric + 评测引擎
│       ├── service/rubric/          # Rubric 模型 + RubricCatalog(三套 rubric) + RubricMetricCapabilities
│       ├── service/ai/              # AiReviewClient + 模板回退 / OpenAI 兼容实现
│       └── web/                     # Controller + DTO + 全局异常处理
│   └── src/main/resources/application.yml
├── frontend/                        # Vue3 + Vite (端口 5173)
│   ├── package.json / vite.config.js / index.html
│   └── src/
│       ├── main.js / App.vue
│       ├── api/index.js             # Axios 实例 + 拦截器
│       ├── store/auth.js            # 轻量 reactive 认证 store
│       ├── router/index.js          # 路由 + 守卫
│       ├── styles/main.css          # 设计系统与响应式
│       ├── components/              # AppSidebar/AppTopbar/StatusBadge/MetricCard/ScoreRing/
│       │                            #  TrendChart/DimensionBars/AvatarBadge/EmptyState/AppIcon/RubricEditor
│       └── views/                   # Login/Register/Dashboard/Submissions/SubmissionDetail/Tasks/TaskDetail/403/404
├── docs/architecture.md             # 架构、认证流程、权限矩阵、数据模型、华为云映射
├── docs/feature-upgrade.md          # 任务生命周期 / 复核治理 / 统计分页 / 可信评分与 AI 复盘
└── README.md
```

---

## 三、环境要求

- JDK 21+、Maven 3.8+、Node 20+、MySQL 8+/9
- 本机已验证：Java 25.0.2 / Maven 3.8.6 / Node 24.21.0 / MySQL 9.7.0

---

## 四、数据库初始化

```sql
CREATE DATABASE IF NOT EXISTS skillproof CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
```

连接信息全部支持环境变量覆盖（默认值适配本地）：

```bash
DB_HOST=127.0.0.1 DB_PORT=3306 DB_NAME=skillproof DB_USERNAME=root DB_PASSWORD=123456
```

启动时 `spring.jpa.hibernate.ddl-auto=update` 自动建表（含 `evidence_artifacts`、`ai_reviews`），并由 `DataSeeder` **幂等**写入演示数据（已存在的教师/学生/任务复用、缺失账号补齐、已有提交跳过）。

---

## 五、环境变量

| 变量 | 默认值 | 说明 |
| --- | --- | --- |
| `SERVER_PORT` | 8081 | 后端端口 |
| `DB_HOST` / `DB_PORT` / `DB_NAME` | 127.0.0.1 / 3306 / skillproof | 数据库连接 |
| `DB_USERNAME` / `DB_PASSWORD` | root / 123456 | 数据库凭据 |
| `APP_ENV` | prod | 运行环境：**未显式设置时默认按 prod 校验（fail-closed）**；本地开发/演示必须显式设置 `dev` |
| `JWT_SECRET` | 内置开发串 | **生产必须覆盖**（至少 32 个字符），JWT 签名密钥 |
| `JWT_EXPIRE_HOURS` | 8 | Token 有效期 |
| `CORS_ORIGINS` | http://localhost:5173,http://127.0.0.1:5173 | 允许的前端来源 |
| `ENGINE_MODE` | mock | 评测引擎：`mock`（模板快速演示）/ `runner`（真实构建+截图） |
| `RUNNER_ENABLED` / `RUNNER_PLAYWRIGHT` | true / true | 真实 Runner 开关 / 截图能力开关 |
| `OBS_ENDPOINT` / `OBS_BUCKET` / `OBS_ACCESS_KEY` / `OBS_SECRET_KEY` | 空 | 对象存储扩展点（不硬编码 AK/SK） |
| `REDIS_HOST` / `REDIS_PORT` | 空 / 6379 | 缓存扩展点 |
| `AI_REVIEW_ENABLED` | false | 是否启用真实 AI 复盘（false 时走模板回退） |
| `AI_REVIEW_BASE_URL` / `AI_REVIEW_API_KEY` / `AI_REVIEW_MODEL` | 空 | OpenAI 兼容 / ModelEngine 配置（不硬编码任何密钥） |
| `AI_REVIEW_TIMEOUT_SECONDS` | 30 | 模型调用超时（秒） |
| 前端 `VITE_API_BASE` | dev 默认 `http://127.0.0.1:8081/api` | 后端基址覆盖 |

---

## 六、启动命令

**后端**

```bash
cd backend
mvn -DskipTests package
java -jar target/skillproof-backend.jar
# 本地开发/演示必须显式 APP_ENV=dev（默认 prod 会触发生产安全校验，未设置将 fail-closed 启动失败）：
APP_ENV=dev ENGINE_MODE=mock java -jar target/skillproof-backend.jar
# IDE 开发模式：在运行配置中设置环境变量 APP_ENV=dev；或 mvn spring-boot:run
# 真实 Runner 模式： APP_ENV=dev ENGINE_MODE=runner java -jar target/skillproof-backend.jar
```

**前端**

```bash
cd frontend
npm install
npm run dev        # http://127.0.0.1:5173
# 生产构建： npm run build ；预览： npm run preview
```

- 前端访问地址：**http://127.0.0.1:5173**
- 后端健康检查：**http://127.0.0.1:8081/api/health**

> 开发模式下前端 Axios 直连 `http://127.0.0.1:8081/api`（后端已开启 5173 的 CORS）；`vite.config.js` 同时配置了 `/api` 代理，可改用相对路径（设置 `VITE_API_BASE=/api`）走同源代理。生产构建默认使用同源 `/api`，可挂 Nginx / Vite 代理。

---

## 七、演示账号

| 角色 | 账号 | 密码 |
| --- | --- | --- |
| 教师 | `zhoumin` | `Teacher@123` |
| 教师 | `chenhao` | `Teacher@123` |
| 学生 | `20230101` ~ `20230106` | `Student@123` |

注册新学生后可立即登录，且只能看到自己的数据。

---

## 八、演示路径（已实测）

1. 未登录访问 `http://127.0.0.1:5173/` → 被守卫重定向到 `/login`。
2. 学生 `20230101 / Student@123` 登录 → 总览只展示个人提交与均分。
3. 学生进入「我的任务」→ 选择任务「用此任务提交」/ 或在提交页「新建模拟提交」→ 状态 `排队中 → 评测中 → 待复核`（约 1.5–2.5s），分数与逐项证据出现。
4. 教师 `zhoumin / Teacher@123` 登录 → 「全部提交」查看所有学生 → 进入详情「教师复核」逐项改分并填写意见 → 状态变为「已复核」，写入 `finalScore`，复核人来自 Token。
5. 学生直接调用 `POST /api/submissions/{id}/review` 被 **403** 拒绝。
6. 顶栏「退出」清除本地 Token 并返回登录页；刷新页面通过 `/api/auth/me` 恢复登录态。
7. 教师可在提交详情「AI 复盘」卡片生成/审批复盘；未配置模型时明确标注「模板回退」。

---

## 九、API 一览

> 除 `register / login / logout / health` 外，均需 `Authorization: Bearer <token>`。

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| POST | `/api/auth/register` | 学生注册，返回 JWT（角色强制 STUDENT） |
| POST | `/api/auth/login` | 登录，返回 `{token, tokenType, expiresIn, user}` |
| GET | `/api/auth/me` | 当前用户信息 |
| POST | `/api/auth/logout` | 无状态登出（204） |
| GET | `/api/health` | 服务健康（`status=ok`、`engineMode=mock/runner`、`capabilities`） |
| GET | `/api/dashboard/summary` | 按角色返回统计（指标/趋势/维度/任务/最近提交） |
| GET | `/api/tasks` | 任务列表 |
| GET | `/api/tasks/{id}` | 任务详情（含 rubric 与提交） |
| POST | `/api/tasks` | 创建任务（仅 TEACHER） |
| GET | `/api/students` | 学生列表（仅 TEACHER） |
| GET | `/api/teachers` | 教师列表（仅 TEACHER） |
| GET | `/api/submissions?status=&sort=` | 提交列表（学生自动过滤为本人；默认仅最终提交，附 `history`） |
| POST | `/api/tasks/{taskId}/submissions` | 创建提交（studentId 取自 Token） |
| GET | `/api/submissions/{id}` | 提交详情（含 `scoreItems`、`dimensions`、`aiReview` 等） |
| POST | `/api/submissions/{id}/review` | 复核（仅 TEACHER，reviewer 取自 Token） |
| GET | `/api/submissions/{id}/artifacts` | 证据文件列表 |
| GET | `/api/evidence/{artifactId}/content` | 证据文件内容（截图/日志等） |
| POST | `/api/submissions/{id}/ai-review` | 生成/重新生成 AI 复盘草稿（仅 TEACHER） |
| POST | `/api/submissions/{id}/ai-review/approve` | 审批通过 AI 复盘（仅 TEACHER） |

统一 JSON 错误：`400 参数错误 / 401 未登录 / 403 无权限 / 409 冲突 / 429 防暴破锁定 / 500 服务器错误`，均带中文 `message`。

---

## 十、自测结果

| 验收项 | 结果 |
| --- | --- |
| `mvn package` 生成可执行 jar | ✅ 成功 |
| `npm run build` 无编译错误 | ✅ 成功（116 modules） |
| 后端 8081，`GET /api/health` | ✅ `status=ok`、`engineMode` 动态 |
| 前端 5173 启动，未登录访问 `/` 跳登录 | ✅ 页面 200 + 客户端守卫 |
| 教师登录、看全部提交 | ✅ |
| 学生登录、仅见本人（访问他人 403） | ✅ |
| 注册成功 / 重复用户名学号 409 / 弱密码 400 | ✅ |
| 错误密码 401 / 无 Token 业务接口 401 | ✅ |
| 学生调复核 403 | ✅ |
| 教师复核改分、状态 REVIEWED、finalScore 更新、reviewer 来自 Token | ✅ |
| 新建提交 → 排队/评测中 → 待复核，证据与分数出现 | ✅ |
| 刷新后 MySQL 持久化、`/api/auth/me` 恢复 | ✅ |
| 窄屏侧边栏隐藏、底部导航 | ✅（CSS 断点 980/760） |
| 双引擎：`ENGINE_MODE=runner` 真实构建/截图与失败路径 | ✅（fixture 成功 / 不存在 fixture 明确失败） |
| metric=Manual/未知 观测点标记「待人工评分」 | ✅（不再伪装为 0 分） |
| 未配置 AI 时 AI 复盘走模板回退并标注 | ✅ |

---

## 十一、当前实现边界

- 评测引擎双实现：`MockEvaluationEngine`（`ENGINE_MODE=mock`，模板快速演示）与 `RunnerEvaluationEngine`（`ENGINE_MODE=runner`，真实构建/预览/三视口截图/README 检查）；`EvaluationEngine` 为接口，可通过配置切换，Mock 保留作为可演示回退。
- Runner 仅对已实现能力自动评分；ESLint / Lighthouse / axe / JUnit 等未执行指标与 Manual/Review/未知 metric 标记为「待人工评分」，不计入 AI 总分，由教师复核打分。
- AI 复盘为**可审核建议**，不修改任何分数或通过状态；未配置模型或被调用失败时回退本地模板并明确标注「模板回退」，不冒充真实模型输出。
- 已包含账号密码登录 / 注册 / 基础 RBAC；**未** 做短信/邮箱验证、第三方登录、找回密码、refresh token。
- 评分规则集中在 `RubricCatalog`；评测引擎与 AI 客户端均为可替换实现。
- 前端 dev 直连后端以规避本地受限网络环境对 Vite 代理出站的影响；生产建议同源 `/api` + 反向代理。
- 本轮**未**接入 OBS 真实上传、CodeArts Webhook、Redis 队列（单独作为下一轮云集成）。

---

## 十二、下一步 & 华为云映射

详见 [`docs/architecture.md`](docs/architecture.md)，要点：

- **CodeArts Repo/Pipeline**：仓库与流水线触发真实评测；
- **CCE / ECS**：评测 Runner 沙箱（Playwright / JUnit / SQL 执行）；
- **OBS**：截图、DOM、日志等证据对象存储；
- **RDS MySQL**：持久化（替换本地 MySQL）；
- **Redis**：排队队列、幂等锁、防暴破计数；
- **ModelArts / ModelEngine**：AI 初评与证据理解模型（已通过 `AiReviewClient` 预留 OpenAI 兼容接入）。
---

## 十三、可信评分与安全修复（本轮）

- **Runner metric 诚实化**：Runner 仍执行真实构建、预览、三视口截图、README/构建产物关键字检查作为**证据**；但因未实现 SSIM / Playwright / Static Analysis / ESLint / Lighthouse / axe 等真实计算，相关观测点一律标记 `MANUAL_REQUIRED`（待人工评分），不再伪自动给分。`/api/health` 的 `capabilities` 仅列真实能力并新增 `runnerEnabled`（`ENGINE_MODE=runner` 但 `RUNNER_ENABLED=false` 时前端显示「Runner 已禁用」）。
- **repoUrl 安全**：默认仅允许 `fixture://` 与 `http(s)://`；`file://` 默认拒绝，需 `RUNNER_ALLOW_LOCAL_FILE=true` 且目录位于 `RUNNER_ALLOWED_LOCAL_ROOTS` 白名单才允许；拒绝绝对路径与网络共享（UNC）。SubmissionService 与 Runner 双重校验，日志对 repoUrl 脱敏。
- **AI 复盘可信化**：仅 `SCORED / REVIEWED` 可生成/审批；模型输出做结构校验（summary/confidence/ref 必须来自真实证据或评分项 code），不合格、解析失败或调用失败统一回退模板并标注 `fallbackReason`；记录评分指纹（rubricVersion + 总分 + 逐项分），教师复核改分后旧复盘变为「已过期」，学生不可见；模型调用在数据库事务外执行。
- **测试**：后端单元测试（`mvn -o test`，当前共 64 例），覆盖 Manual/未知 → `MANUAL_REQUIRED`、repoUrl 白名单、AI 引用/解析校验、评分指纹过期、code 全局唯一。
- **已知**：首页「评测中」卡片改为仅统计 `RUNNING`，与跳转 `status=RUNNING` 一致（不再混入 QUEUED）。
---

## 十四、本轮补充：Mock 标识、评分可用性与真实 README 检查

- **Mock 模式明确为演示**：默认 `ENGINE_MODE=mock` 为模拟演示模式；登录页/总览页与提交详情显示「Mock 模拟演示模式」提示，Mock 评分项证据统一以 `[模拟演示数据]` 开头，summary 明确「Mock 模拟评测，非真实检测」，不再出现“真实 SSIM/Playwright/JUnit/SQL 执行”表述；CSV 新增「数据来源 / 自动评分项数 / 待人工评分项数」列。
- **评分可用性口径**：提交列表/详情新增 `autoScoredCount`、`manualRequiredCount`、`scoreAvailable`、`mockData`。当 `autoScoredCount == 0` 时后端 `totalScore` 不落 0（保持 null），摘要写「0 项自动评分，N 项待人工评分」，前端总分显示「— / 待人工评分」；Dashboard 平均分/通过率/最高分仅统计存在自动评分项或教师终评的提交（`scoreScope` 字段说明）。
- **真实 README 规范检查**：`readme` 加入可自动化 metric（`RubricMetricCapabilities` / `RubricScoringPolicy`），WEB-101 模板 readme metric 改为 `README`；Runner 真实读取工作区 `README.md` / `README`，校验非空与运行/安装说明，证据记录文件名、字符数、是否含运行说明；缺失时真实 0 分；其余 SSIM/Playwright 等仍待人工。fixture `web-101` 已包含运行说明。
- **AI 复盘边界**：历史 `scoreFingerprint == null` 且当前指纹非空时判为过期；confidence 缺失/非数字/越界严格拒绝并回退模板；nextSteps 校验字符串数组、数量与长度上限；source 由服务端决定。
- **测试**：`mvn -o test` 实际执行 **64** 个单元测试（含 P0 服务级测试、Runner 日志 pump 尾部完整性与超时分支测试、生产配置白名单与 fail-closed 测试）；`npm run build` 通过（116 modules）。
---

## 十五、Runner 端到端验收

默认 `ENGINE_MODE=mock` 仅用于本地演示；比赛/验收请使用 runner 模式。仓库提供可重复执行的端到端验收脚本：

```powershell
powershell -ExecutionPolicy Bypass -File scripts/verify-runner.ps1
```

前置条件：本地 MySQL 可用、`node`/`npm` 可执行、安装 Edge 或 Chrome。

脚本行为：启动前检查 8084 端口是否空闲（被占用则直接失败且不终止既有进程）→ 以 `APP_ENV=dev ENGINE_MODE=runner SERVER_PORT=8084` 启动后端 → 校验 `/api/health`（`engineMode=runner`、`runnerEnabled=true`、capabilities 含 README 检查）→ 用当前 WEB-101 模板创建新任务 → 两名学生并发提交 `fixture://web-101`（断言 readme 为 `AUTO_EVALUATED` 且满分、`autoScoredCount >= 1`、`scoreAvailable=true`、3 张截图与 build.log/console.log/test-report 证据）→ 再提交 `fixture://does-not-exist`（断言 FAILED 且摘要含「示例项目不存在」）→ 退出时无论父进程是否已退出都清理本次启动的整个进程树，等待并确认 8084 端口已释放（未释放则非零退出且不打印「已停止」），仅终止本次进程树，不误杀无关 java/node。脚本会打印 parentPid、实际监听 8084 的 javaPid、portReleased、taskId、submissionId、readme 分数与证据数量，并验证动态端口下并发 Runner 互不冲突。

---

## 十六、本轮安全与稳定性修复

- **JWT 服务端吊销**：`users.token_version` + JWT `tv` claim；退出登录递增版本，旧 token 立即失效；认证过滤器验签后校验用户存在、状态 `ACTIVE` 且版本一致。历史无 `tv` 的 token 按版本 0 兼容，直到过期或退出/版本递增。
- **repoUrl SSRF 限制**：`http(s)://` 会解析 host 的全部 IPv4/IPv6 地址，拒绝回环、私网、链路本地、CGNAT（100.64/10）、IPv6 unique-local（fc00::/7）等地址；可选 `RUNNER_ALLOWED_GIT_HOSTS`（精确或子域白名单）。保留 `fixture://` 与白名单内的 `file://`；日志继续脱敏。
- **Runner 并发端口**：Node 预览服务改为 `port=0` 由操作系统分配空闲端口，仅绑定 `127.0.0.1`，通过日志回传实际端口给 Java；不再使用 `4400 + submissionId % 500` 固定公式。
- **安全边界**：当前 Runner **仍不是容器沙箱**，会直接执行学生仓库的构建脚本和 Node 预览服务，只适合可信学生或本机演示；生产需隔离的执行环境。
- **本轮范围之外**：OBS 真实上传、Redis 队列、CodeArts Webhook、真实 SSIM / Lighthouse / Playwright 自动评分仍未实现，不应视为已完成。
---

## 十七、遗留问题修复与运行约定（最新）

- **运行模式（fail-closed + 白名单）**：`APP_ENV` 仅支持白名单 **{prod, dev}**；默认 **`prod`**——未显式设置 `APP_ENV` 时按生产要求校验（漏配不会再静默降级为 dev/mock），此时必须 `ENGINE_MODE=runner`，否则启动失败；`production`、`prd`、拼写错误等白名单外取值一律启动失败并提示「不支持的 APP_ENV=<值>」。`JWT_SECRET` 除拒绝空值与内置开发默认串外，还拒绝短于 **32 个字符**的密钥。本地开发/演示与测试必须显式设置 `APP_ENV=dev`（测试配置已固定 `skillproof.env=dev`），并设置正确的 `CORS_ORIGINS`。
- **JWT 吊销**：logout 递增 `users.token_version`，旧 token 立即 401；禁用用户（`status != ACTIVE`）旧 token 也由认证过滤器拒绝。
- **repoUrl SSRF**：http(s) 解析 host 全部地址并拒绝回环/私网/链路本地/CGNAT/IPv6 unique-local；`RUNNER_ALLOWED_GIT_HOSTS` 可配置精确/子域 Git 主机白名单。`git clone` 使用 `git -c http.followRedirects=false clone --depth 1` 并在 clone 前再次校验。**残余风险**：校验与 clone 之间的 DNS rebinding 无法仅靠该策略彻底消除，生产需网络层出口限制/固定解析。
- **Runner 进程与日志**：npm/cmd 子进程统一通过 `killProcessTree` 递归终止。日志上限统一为单一常量 `LOG_BYTE_LIMIT = 1MB`（pumpLog 实时写与 trim 截断共用，不存在 2MB/1MB 不一致），超出部分丢弃并写完整截断提示。每个进程的日志 pump 线程与其 `Process` 关联：`runCommand/runProcess` 在返回前会 `awaitPump`（有界超时）等待日志线程收尾；预览 server 在 `killProcessTree` 之后同样等待其日志线程结束再保存 `console.log` 证据，避免尾部丢失或与 trim 并发截断。超时后先关闭子进程输入流解除阻塞并再有限等待；若仍无法收尾，本次 Runner 评测直接失败并记录原因，不会保存可能不完整的日志后声称成功。预览端口由 Node `port=0` 系统分配并回传，仅绑定 `127.0.0.1`。
- **Runner 安全边界**：仍非容器沙箱，直接在宿主机执行学生构建脚本和 Node 预览，仅适用于可信输入/本机演示；`/api/health` 返回 `runnerSandbox=false` 与 `runnerSecurityNote`，Dashboard 同步提示。生产/公网需 Docker 或低权限隔离，本轮未实现。
- **健康检查诚实声明**：`/api/health` 的 `integrations` 明确标注 `obs=未接通（占位实现）`、`redis=未接通`、`codearts=未接通`、`aiReview=未启用（模板回退）`；`evaluationCapabilities` 仅声明 README 为自动指标，其余仍为待人工。
- **Runner 验收脚本**：`scripts/verify-runner.ps1` 要求 Node/npm，缺失时明确 SKIPPED；覆盖两名学生并发成功、README 满分、其余指标不得出现自动分、fixture 不存在 FAILED；结束后清理本次启动的整个进程树并确认 8084 端口释放（输出 parentPid/javaPid/portReleased），同时清理本次本地证据目录。
- **测试**：`mvn -o test` 当前 **64 个测试全部通过**（0 failure、0 error、0 skipped）；前端 `npm run build` 通过（116 modules）。
- **Runner 验收脚本时效校验**：`scripts/verify-runner.ps1` 启动前会校验 `target/skillproof-backend.jar` 是否晚于 `backend/src/main` 与 `pom.xml` 的最新修改时间，过期直接失败并提示执行 `mvn -o -q -DskipTests package`；启动前还会检查 8084 端口是否空闲（被占用则失败且不终止既有进程）；脚本显式设置 `APP_ENV=dev ENGINE_MODE=runner` 并在 `finally` 恢复；结束打印本次 `taskId`、`submissionId`、`parentPid`、`javaPid`、`portReleased`。脚本仅清理本地 `data/evidence/<submissionId>` 目录，不自动删库。
- **QA 数据清理（人工）**：`verify-runner.ps1` 每次运行都会在本地 MySQL 新建 QA 任务与提交记录且不自动删除。清理时只按脚本输出的 `taskId`/`submissionId` 精确删除对应任务、提交、评分项与证据元数据记录（建议先备份），禁止按标题/时间等模糊条件批量删除，避免误删原业务数据。本轮检测遗留 QA 数据：`taskId=19`，`submissionIds=45,46,47`；本轮验收再次运行 smoke 生成：`taskId=20`，`submissionIds=48,49,50`；每次运行 smoke 都会生成新 ID，请另行记录。
- **本轮明确未实现（不得视为已完成）**：华为云 ECS/CCE 部署、OBS/Redis/CodeArts Webhook 对接、Linux/ECS 浏览器截图路径适配、Docker/低权限沙箱、真实 SSIM/Playwright/ESLint/Lighthouse/axe 自动评分。
- **自动评分范围**：本轮仍仅 README 为真实自动指标；Git 提交规范、静态结构、ESLint/Lighthouse/axe、SSIM/Playwright 未实现真实执行，保持 `MANUAL_REQUIRED`，未声称“完整 AI 自动评分”。