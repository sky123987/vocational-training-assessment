# SkillProof · 架构说明

本文档说明认证流程、权限矩阵、数据模型、评分模型、真实评测管线设计、华为云映射与迭代路线。

---

## 1. 总体架构

```
┌──────────────┐      HTTPS/JSON       ┌───────────────────────────┐
│  Vue3 SPA    │ ────────────────────▶ │  Spring Boot 4 (端口 8081) │
│  (Vite 5173) │ ◀──────────────────── │  Web MVC + Security + JPA │
└──────────────┘   Bearer JWT          └───────────┬───────────────┘
                                                    │
                     ┌──────────────────────────────┼──────────────────────────┐
                     ▼                              ▼                          ▼
              ┌────────────┐              ┌──────────────────┐        ┌───────────────────┐
              │ MySQL (RDS)│              │ 评价引擎(可插拔)  │        │ 队列 / 缓存(Redis) │
              │ 6 张业务表  │              │ Mock→真实Runner   │        │  QUEUED 投递/幂等  │
              └────────────┘              └──────────────────┘        └───────────────────┘
```

后端分层：`domain`（实体/枚举）→ `repo`（JPA）→ `service`（业务/评分）→ `web`（Controller/DTO）；横切：`security`、`config`。Controller 不含业务逻辑，评分规则集中在 `service/rubric/RubricCatalog`。

---

## 2. 认证流程（JWT + BCrypt）

1. **注册**：`POST /api/auth/register` → 校验用户名唯一、密码强度（≥8 位含字母数字）、学号规则；`students` 与 `users` 在同一事务创建（角色强制 `STUDENT`，学号已存在且未绑定则复用绑定，已绑定返回 409）→ 返回 JWT 自动登录。
2. **登录**：`POST /api/auth/login` → 查用户；禁用账号 403；BCrypt 校验失败或用户不存在统一返回「账号或密码错误」(401)；成功签发 JWT（HS256，`JWT_SECRET` 签名，有效期 8h）。
3. **鉴权**：前端请求拦截器附加 `Authorization: Bearer <token>`；后端 `JwtAuthenticationFilter` 解析并写入 `SecurityContext`（principal 为 `JwtUserPrincipal`：userId/username/role/studentId/teacherId）。
4. **恢复**：刷新页面调用 `GET /api/auth/me` 恢复用户信息（无 Token 返回 401）。
5. **登出**：无状态 JWT，前端清除本地 Token；后端 `logout` 返回 204。
6. **防暴破**：同一用户名连续失败 5 次锁定 5 分钟（`LoginAttemptService` 内存实现），命中返回 429。

安全要点：`/api/auth/**` 并非整体放行——仅 `register/login/logout` 与 `/api/health` 公开，`/api/auth/me` 等仍需认证；401/403 均由 `RestAuthenticationEntryPoint` / `RestAccessDeniedHandler` 返回 JSON，不返回 HTML 登录页。

---

## 3. 权限矩阵

| 能力 | STUDENT | TEACHER | ADMIN(枚举预留) |
| --- | :---: | :---: | :---: |
| 学生自助注册 | ✅ | ❌（管理员开通） | — |
| 查看任务列表 / 详情 | ✅ | ✅ | ✅ |
| 创建/发布任务 | ❌ | ✅ | ✅ |
| 查看学生/教师列表 | ❌ | ✅ | ✅ |
| 创建提交（studentId 取自 Token） | ✅ | ❌（MVP 不支持代提交） | ❌ |
| 查看提交列表 | 仅本人 | 全部 | 全部 |
| 查看提交详情 | 仅本人（他人 403） | 全部 | 全部 |
| 复核/改分（reviewer 取自 Token） | ❌ 403 | ✅ | ✅ |
| 查看统计 | 个人维度 | 全局 | 全局 |

> 前端隐藏无权限入口仅为体验优化；后端通过 Service 层归属校验 + Security 配置做**真实鉴权**（例如学生调用复核接口返回 403）。

---

## 4. 数据模型（6 张表）

| 表 | 关键字段 | 约束 |
| --- | --- | --- |
| `students` | id, student_no, name, class_name, avatar_color, created_at | student_no 唯一 |
| `teachers` | id, name, title, department, avatar_color | — |
| `users` | id, username, password_hash, role, student_id, teacher_id, status, created_at, last_login_at | username 唯一；student_id / teacher_id 各自唯一（一个学生/教师最多一个账号） |
| `training_tasks` | id, code, title, description(LONGTEXT), track, difficulty, status, deadline, max_score, rubric_json(LONGTEXT), created_at | code 唯一 |
| `submissions` | id, task_id, student_id, repo_url, commit_id, status, total_score, final_score, submitted_at, evaluated_at, duration_ms, summary_text(LONGTEXT), reviewer_id, review_comment(LONGTEXT), reviewed_at | 外键 task/student/reviewer |
| `score_items` | id, submission_id, dimension_code/name, item_code/name, weight, score, max_score, evidence(LONGTEXT), comment(LONGTEXT), source, confidence, sort_order | 外键 submission |

状态枚举：`TaskStatus{DRAFT,PUBLISHED,ARCHIVED}`、`SubmissionStatus{QUEUED,RUNNING,SCORED,REVIEWED,FAILED}`、`UserRole{STUDENT,TEACHER,ADMIN}`、`UserStatus{ACTIVE,DISABLED}`。长文本字段显式 `columnDefinition="LONGTEXT"`，避免 Hibernate 生成 tinytext 截断 rubric JSON。

---

## 5. 评分模型（Rubric）

三套内置 rubric，任务通过 `code` 关联（`RubricCatalog` 统一管理）：

- **WEB-101 响应式商品列表页**：视觉还原 30（桌面15/平板8/移动7，SSIM）、功能正确 30（搜索/加购/空态路由，Playwright）、代码质量 20、性能与可访问性 10（Lighthouse/axe）、工程规范 10。
- **JAVA-201 图书借阅 REST 服务**：功能正确 30、代码质量 20、数据持久化 20、工程化 15、运行与可观测 15。
- **DB-301 校园选课数据库设计与查询**：库表设计 30、查询能力 20、结果正确 30、安全与事务 20、过程规范 10。

统一结构：

```json
{ "title": "Web 前端开发实训",
  "dimensions": [
    { "code": "visual", "name": "视觉还原", "weight": 30, "color": "#6366f1",
      "items": [ { "code": "desktop", "name": "桌面端还原", "max": 15, "metric": "SSIM" } ] } ] }
```

---

## 6. Mock 评测管线（当前）

```
createSubmission (事务)
   └─ afterCommit → EvaluationEngine.evaluateAsync(id)   @Async(evaluationExecutor: core2/max4/queue200)
        ├─ markRunning(id)      独立事务：QUEUED → RUNNING（前端可轮询观察到）
        ├─ Thread.sleep(1.5~2.5s) 模拟采集与打分
        ├─ 解析 rubric，逐项按确定性比例(0.72~0.93)生成分数 + 固定 jitter（以 submissionId+itemCode 作种子，可复现）
        ├─ 生成中文 evidence / comment / source=AI / confidence 0.86~0.95
        └─ complete(id, items, total, durationMs, summary)  独立事务：删除旧项→写 score_items→SCORED
```

- 事务提交后再触发，避免异步线程读不到数据；状态拆分独立事务保证可见性。
- 启动恢复 `StartupEvaluationRecovery`：把遗留 `RUNNING` 复位为 `QUEUED` 并重新投递全部 `QUEUED`，防止进程重启造成永久卡住。
- 复核：仅 `SCORED` 可复核；逐项改分后重算 `final_score = Σ item.score`，写 reviewer/review_comment/reviewed_at，状态 → `REVIEWED`。

### 真实评测管线（替换点）

`EvaluationEngine` 为接口，`MockEvaluationEngine` 可替换为真实 Runner：拉取 CodeArts 仓库 → CCE/ECS 沙箱执行 Playwright/JUnit/SQL → 采集截图/DOM/用例结果/代码度量 → 落 OBS → 模型或规则打分 → 写入 `score_items` 证据。流程与状态机保持不变，仅替换 `evaluateAsync` 内部实现。

---

## 7. 华为云资源映射

| 能力 | 华为云服务 | 说明 |
| --- | --- | --- |
| 代码托管 / 触发 | **CodeArts Repo / Pipeline** | 学生仓库、Commit 拉取、触发评测 |
| 评测 Runner | **CCE / ECS** | Playwright / JUnit / SQL 隔离沙箱执行 |
| 证据存储 | **OBS** | 截图、DOM、日志、报告对象存储（`OBS_*` 环境变量） |
| 持久化 | **RDS for MySQL** | 替换本地 MySQL（`DB_*` 环境变量） |
| 队列 / 缓存 | **Redis (DCS)** | QUEUED 队列、幂等锁、防暴破计数（`REDIS_*`） |
| AI 初评 / 证据理解 | **ModelArts / ModelEngine** | 视觉还原比对、评语生成、证据归因 |
| 部署 | **CCE** 容器化后端/前端 | 前后端镜像、反向代理、HTTPS |

所有凭据均通过环境变量注入，代码不硬编码 AK/SK。

---

## 8. 迭代路线

1. **真实评测接入**：实现 `RealEvaluationEngine`，对接 CodeArts + CCE 沙箱 + OBS。
2. **异步可靠化**：用 Redis Stream/延迟队列替换进程内线程池，支持重试、死信、幂等。
3. **AI 增强**：ModelArts 视觉对比（SSIM/结构相似度）、测试覆盖度、代码质量静态分析，证据自动溯源到代码行。
4. **账号体系**：管理员端（用户/教师开通、禁用）、邀请码注册、找回密码、refresh token。
5. **教学闭环**：班级/课程维度统计、成绩导出、任务模板库、学生申诉与二次复核。
6. **可观测性**：接入日志/指标/链路追踪（LTS/AOM），评测耗时与失败率大盘。

---

## 9. 安全清单

- 密码仅 BCrypt 哈希存储；日志不打印密码/Token。
- JWT 密钥来自 `JWT_SECRET`；`reviewerId/studentId` 一律取自 JWT，不由前端传入。
- CORS 仅允许配置的前端来源；无 Token/无效 Token 统一 401 JSON，权限不足 403 JSON。
- 登录失败计数锁定，避免暴力破解。