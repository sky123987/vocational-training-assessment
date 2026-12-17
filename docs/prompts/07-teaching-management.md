# 给 CodeArts 的提示词｜07 教学管理功能

> 仓库为 `C:\Users\lx\Desktop\vocational_training_assessment`。执行前先实际阅读 `Student`、`Teacher`、`TrainingTask`、`User`、`AccessScopeService`、`TaskService`、`AnalyticsService`、`DashboardService`、`ExportService`、任务/学生/教师控制器、前端路由与现有页面。基线以 2026-12-15 为准；若与源码不一致以源码为准。

## 任务

把当前只有“学生/教师 + 用逗号字符串记班级”的系统，补成一套可用于课程教学的最小**课程—教学班—名册—任务分配—学习进度—报表—站内通知**闭环，同时保持原有认证、任务、提交、复核、统计与 API 兼容。初赛本地运行，不部署、不接外部教务系统。

本任务不做 01 的真实评分、02 的新任务类型、05 的队列、06 的防作弊、08 的 AI 模型；不重做 JWT/BCrypt/学生自助注册，不做选课/排课/考勤/收费等大而全的教务。

## 当前基线

- 领域模型只有 `Student(studentNo,name,className,avatarColor)`、`Teacher(name,title,department,managedClasses)`、`TrainingTask.targetClasses`（逗号分隔字符串）和 `User(role, student_id, teacher_id)`；没有 Course、教学班、选课关系、班级归属表。
- 教师 `managedClasses` 与任务的 `targetClasses` 决定可见范围，`AccessScopeService` 已实现并有多组越权回归测试（学生任务/提交/详情、教师范围）；任何改造必须保持或收紧权限，不能放宽。
- 教师/学生已有认证、任务生命周期/截止/补交、重复提交 supersede、rubric 自定义与版本、评分/复核历史、审计、CSV 成绩导出、分页筛选、仪表盘与增长趋势。
- 当前使用 `ddl-auto=update` + 兼容迁移，数据库是现有 `skillproof`（有 21+ 任务和 QA 数据）；不得清库。演示教师 `zhoumin`、`chenhao`，学生 `20230101` 等。
- 64 个后端测试、前端构建通过；前端有 Dashboard、Tasks、TaskDetail、Submissions、SubmissionDetail、Audit 等页面；没有课程/班级管理页和通知中心。

## 必须实现

### 1. 课程、教学班、成员关系（新领域模型）

新增（命名可自定，语义必须完整）：

- `Course`：id、code（唯一）、name、description、ownerTeacherId、createdAt/updatedAt。
- `TeachingClass`：id、code（唯一）、name、courseId（可空/必须有明确选择）、term（学期，字符串）、ownerTeacherId、status（ACTIVE/ARCHIVED）、createdAt/updatedAt。
- `ClassEnrollment`：classId、studentId、joinedAt、status（ACTIVE/WITHDRAWN），`(classId, studentId)` 唯一；学生一个班/多班由数据语义明确，不重复插入。
- `class_teachers`（教师协作）：classId、teacherId、role（OWNER/CO_TEACHER）、加入时间；OWNER 全权管理，CO_TEACHER 可查看名册/任务/报表与复核，但不能移除 OWNER/删除班级（或定义清晰规则并测试）；至少允许一个班有多位教师。
- `task_classes`：任务与教学班关联；`TrainingTask.targetClasses` 作为兼容投影可以保留，但访问控制、分配、报表必须基于新的关联表/统一服务，不能两套规则各说各话。

迁移与兼容：

- 启动时幂等回填：把已有 `students.class_name` 的不同班级生成教学班并入班；把 `teachers.managed_classes` 映射为 OWNER/CO_TEACHER 关系；把现有任务的 `targetClasses` 按名称映射成 `task_classes`。对无法映射的名称（空格/历史脏数据）记录并保留原值，不得静默丢任务/学生。
- 旧 API 不传班级/课程字段仍可用；现有任务、提交、成绩、证据、审计不能丢，旧数据可打开；重复启动不重复建班/入班。
- 统一 `AccessScopeService`（及任务/提交/导出/统计查询）：ADMIN 全部；教师可访问自己 OWNER/CO_TEACHER 班级和这些班级关联的任务/提交；学生只访问 PUBLISHED 且分配给自己 ACTIVE 班级的任务、自己的提交；任何角色不得看到别的班名册/成绩。若旧任务没有 class 关联，按兼容回退规则保持原行为并测试，不能默认放开。
- 教师创建/编辑任务时可多选教学班；移除某班时如果已有该班学生的提交/成绩，必须保护历史：推荐阻止静默移除或保留历史访问并明确提示，必须有测试；不能造成学生/教师突然查不到已产生的成绩。

### 2. 班级与名册管理 API/UI

- 课程/教学班 CRUD（教师只管理自己拥有/协作的；ADMIN 可按现有规则管理全部），分页/搜索；归档/恢复；校验唯一 code、名称、学期；同一教师不能重复创建同 code。
- 名册：按班级分页查看学生（studentNo、name、注册状态/User 是否绑定、入班时间）；单个按学号添加/移出（软移除）；添加不存在的 Student 时是报错还是创建必须明确并在 UI 提示，不能悄悄生成脏账号；不得修改已有学生的姓名/学号来覆盖另一人。
- CSV 批量导入（教师仅自己的班）：
  - 接收 UTF-8（兼容 BOM）CSV，表头至少 `studentNo,name`；支持前端选择文件；解析遵循基本引号/换行；限制行数/文件大小；错误行给出**行号 + 原因**。
  - 幂等：同名/同学号已在班则跳过；同学号但姓名冲突、重复学号、空值、格式错误要逐行报错；部分成功时明确成功/跳过/失败数量（或全有或全无，但必须与 UI/文档一致）。
  - **不要在 CSV 中接收明文密码、不要批量创建可登录账号**；已有 Student 通过自助注册绑定；导入只建/更新名册和入班记录。若另行生成临时账号，必须随机、BCrypt、一次性/强制改密，本轮可不做；UI 显示未注册提示。
  - 导入结果写审计摘要（操作者/班级/成功失败数，不放无关隐私）。

### 3. 学生端：我的课程/班级与待办

- 学生只能看到自己 ACTIVE 入班的课程/教学班（课程名、教师、学期），以及分配给这些班的已发布任务：任务标题、截止时间、是否已提交/待评测/已评分、是否补交/逾期；无任务时给出清晰空态。
- 现有“我的任务”/提交/详情继续可用；新增/改造不改变学生只能看自己的提交的权限。首页或侧栏有入口，学生不显示教师管理页。
- 当前任务查询/仪表盘的可见任务数量在迁移后应与基线一致（用实际旧数据对照），不能因新表缺失变成空。

### 4. 教师端：班级工作台、任务分配、报表与导出

- 教师“教学管理”入口：我的课程/教学班列表、创建/编辑、进入班级；班级详情含：
  - 名册与导入；
  - 已分配任务（标题、状态、截止、提交数/人数、待复核数）；
  - 学生进度：每人每任务已提交/未提交/待评测/已评分/待复核、总分/最终分；支持任务筛选；
  - 班级报表：提交率、平均分/最终分、通过率、待复核数、未提交名单；明确数据来源与 null 处理，不能把待人工评分当 0 拉低均值；
  - CSV 导出班级成绩/进度（复用现有导出权限与安全策略，加 class/task 过滤；导出内容不含密码/token；编码兼容 Excel）。
- 任务创建/编辑表单可选择任课班级（至少多选）；现有自定义 rubric、发布/截止/归档、补交、复核 UI 不破坏；任务列表显示分配的班级。
- 查询/统计/导出统一分页与权限；避免明显 N+1（现有逐任务加载问题如还在，修复或说明）。保持现有教师仪表盘与统计接口字段兼容，可按 class 选择。

### 5. 站内通知（最小可用）

- 新增 `notifications`（id、userId、type、title、body、link、readAt、createdAt），不接邮件/短信/第三方。
- 触发：任务发布给某班 → 该班 ACTIVE 学生的“新任务”通知；教师完成复核/最终成绩 → 学生“成绩已复核”通知；班级导入完成? 仅给操作者一条汇总（可选）；任务截止前提醒可用简单定时/前端展示，不做复杂调度。
- 接口：当前用户自己的通知列表（分页）、未读数量、标记单条/全部已读；只能读写自己的；链接只允许站内安全路径。前端顶部/侧栏通知入口和未读徽标，点击跳转并标已读；无通知账号不报错。
- 通知正文不要暴露他人隐私或成绩细节以外的敏感信息；任务/成绩权限仍以实际详情 API 为准。

## API、前端与兼容要求

- 建议 API（命名可调整，但行为要在 README/最终报告列清）：`/api/courses`、`/api/classes`、`/api/classes/{id}`、`/api/classes/{id}/students`、`/api/classes/{id}/students/import`、`/api/classes/{id}/tasks`（或任务请求里带 `classIds`）、`/api/classes/{id}/overview`、`/api/classes/{id}/export`、`/api/notifications`、`/api/notifications/unread-count`、`/api/notifications/{id}/read`、`/api/notifications/read-all`。
- 保持现有 `/api/tasks`、`/api/tasks/{id}/submissions`、`/api/submissions`、`/api/auth/*` 的兼容；新增 `classId`/`courseId` 过滤时仍执行原权限规则。
- 前端新增教师“教学管理”页面/班级详情、学生“我的课程/班级”或待办、通知入口；使用现有设计系统/组件风格与中文 UI；表单错误显示后端中文 message；409/403 正确处理；无权限路由拦截。移动端可用。
- 审计：课程/班级/名册/导入/分配/通知触发等关键管理操作记录到现有 `AuditLog`（操作者、资源、动作、结果；不记录密码/密钥/完整 CSV 隐私）；教师只能看已有权限范围内的审计。
- 所有实体校验必须有中文错误消息和 400/403/404/409 合理语义；不要新增云密钥/第三方 SDK；不改变 `application.yml` 中安全默认值。

## 验收与验证

1. `mvn -o -q test` 全部通过（原 64 + 新增）；新增测试至少覆盖：迁移/回填幂等、课程/班级 CRUD 权限、名册添加/移除/唯一性、CSV 正常+BOM+引号+无效行+重复+姓名冲突、学生/教师/ADMIN 访问范围（跨班与跨教师越权 403）、任务分配与历史成绩保护、班级报表/导出数值（null 不当 0）、通知触发与已读权限、旧任务/旧提交回归。
2. `npm run build` 通过；`mvn -o -q -DskipTests package` 成功，jar 晚于源文件。
3. 用真实旧库或临时 QA 数据实际走通：教师登录 → 创建课程/班级 → 导入 CSV → 分配已有任务 → 学生登录看到课程/待办 → 提交/复核 → 教师看班级进度/导出 → 学生收到通知并已读。报告真实输出，不以单测替代全部。
4. 确认学生不能访问教师管理 API/其他班名册；教师不能访问未授班级；清理测试数据或说明保留原因。
5. 最终报告：新增/修改文件、表结构/迁移策略、API 与权限矩阵、前端入口、测试与命令结果、已知限制。禁止只说“已完成”。

## 明确不做

真实云部署/ECS/CCE/OBS、外部教务/学校统一身份/钉钉/微信通知、视频考勤/人脸/监考、自动排课、支付、完整 LMS、多租户 SaaS；不重写 01/02/05/06/08 的功能；不开放教师自助注册或放宽现有学生注册规则。
