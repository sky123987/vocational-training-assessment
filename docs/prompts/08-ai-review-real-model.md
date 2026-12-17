# 给 CodeArts 的提示词｜08 将 AI 复盘接入真实模型

> 仓库为 `C:\Users\lx\Desktop\vocational_training_assessment`。执行前先读 `AiReviewService`、`AiReviewDataLoader`、`OpenAiCompatibleAiReviewClient`、`TemplateAiReviewClient`、`AiReviewController`、`AiReviewDraft/Input/OutputValidator/Fingerprint`、`application.yml`、提交详情页和现有 AI 测试。

## 任务

把已经具备“教师生成 → 审核 → 审批 → 学生可见”流程的 AI 复盘，从默认模板/可配置兼容客户端升级为**可实际接入真实 OpenAI Chat Completions 兼容模型**的可靠功能：有凭据时真实调用、没有凭据或调用失败时不伪装真实模型、提示词与输出可追溯、教师可审核、学生只看到批准且未过期的复盘。初赛本地调用，不做云部署，不把 API Key 暴露给前端。

本任务不改变评分公式/成绩，不做 01/02/05/06/07，不接云上 ModelArts/ModelEngine 托管（兼容其 OpenAI 接口即可）。

## 当前基线与已知问题

- `OpenAiCompatibleAiReviewClient` 已能读取 `skillproof.ai-review.enabled/base-url/api-key/model/timeout-seconds`，向 `base/chat/completions` 发请求；当前无重试、无 `response_format`/兼容差异处理，错误信息只保留异常类型/HTTP 状态（这是好的）。
- `application.yml` 默认 `AI_REVIEW_ENABLED:false`、BASE_URL/API_KEY/MODEL 为空；`AiReviewService.generate` 在**模型调用或输出校验失败时会静默回退 Template**，返回 200；虽然 `source=TEMPLATE`，但教师可能误以为是真实 AI。需要把失败路径说清楚，默认不要静默回退。
- `TemplateAiReviewClient` 是本地规则模板，只能明确标注 `TEMPLATE`；`AiReviewService` 对 `SCORED/REVIEWED` 才允许生成/审批，评分指纹变化会过期，学生只拿 APPROVED 且未过期；这些语义必须保留。
- `AiReviewDataLoader` 已限制日志摘录（build.log/test-report 1500 字符）、最多 20 个证据文件名，读取提交快照；当前发送给模型的是任务/rubric/逐项分/证据文件名/日志摘录，不含学生姓名（保持最小化）。`AiReview` 已存 model/promptVersion/scoreFingerprint；当前 model 名在模板回退时是 `template-fallback`。
- 本机未提供真实模型凭据；API Key 只能由用户后续通过环境变量提供。不要伪造真实调用测试，不要把 DSH/本机其他应用的凭据拿来用，不要写入仓库或日志。

## 必须实现

### 1. 明确的运行模式和配置

- 支持三种明确语义（命名可自定）：
  - `AI_REVIEW_ENABLED=true` 且 baseUrl/apiKey/model 完整：真实模型模式；调用失败不得悄悄用 Template 冒充成功；
  - 未启用/未完整配置：不调用外部服务，返回明确“AI 复盘未配置/未启用”（或不生成 AI），可在界面提示；是否允许显式 Template 演示必须由配置开关决定；
  - 显式 `template`/`fallback` 演示模式：只在明确开关（默认关闭）或教师明确选择时使用模板，响应必须保留 `source=TEMPLATE`、fallback 原因，并在 UI 醒目标注“非真实模型”。
- 配置项（环境变量）至少：`AI_REVIEW_ENABLED`、`AI_REVIEW_BASE_URL`、`AI_REVIEW_API_KEY`、`AI_REVIEW_MODEL`、`AI_REVIEW_TIMEOUT_SECONDS`、`AI_REVIEW_MAX_RETRIES`（可选 `AI_REVIEW_TEMPERATURE`/`AI_REVIEW_MAX_TOKENS`、`AI_REVIEW_JSON_MODE`、`AI_REVIEW_ALLOW_TEMPLATE_FALLBACK`，按需）。不要在前端返回或日志打印密钥；不要把默认值写死为某一家厂商。README 提供 OpenAI 兼容配置示例（占位符）及 DeepSeek/通义等兼容端点说明，但以用户环境实际值为准。
- 启动/健康信息：`/api/health` 可报告 AI 是否已配置（boolean，不返回 key/baseUrl 中的凭据），前端能解释 disabledReason；配置错误（enabled=true 但缺字段）要清晰提示，不能到调用时才模糊失败。
- 用户未提供 API Key 时，不要把模板结果标为真实模型；我们稍后会在本地通过环境变量配置并做一次真实调用确认。

### 2. 真实 HTTP 调用的健壮性

- 保持 OpenAI Chat Completions 协议：POST `<base>/chat/completions`，如用户给的是 base 不带 `/v1` 时遵循用户给的路径约定（README 说明）；解析 `choices[0].message.content`（字符串或分段 text 数组），严格解析 JSON。
- 超时用连接+请求超时；对网络错误、HTTP 408/429/5xx 做**有限重试**（默认最多 2 次，指数退避+总预算；重试仅一次生成内，不重复落库）；对 400/401/403/404 等配置/认证/请求错误不无意义重试并给出可操作的中文错误（不泄露 key/Authorization/完整上游响应）。
- 可选 JSON 模式：若 provider 支持并配置 `AI_REVIEW_JSON_MODE=true`，发送 `response_format: {"type":"json_object"}`；不支持时不能因此失败；默认兼容模式不依赖该字段。提取代码围栏内 JSON 时仍要严格校验。
- 对模型输出做严格结构校验：summary 必填且长度合理；strengths/weaknesses 每个 `text` 必填、`ref` 必须引用真实评分项 code 或真实证据文件名；nextSteps 必须是字符串数组；confidence 必须是 0~1 有限数字；拒收空/超长/非 JSON/缺字段输出。校验失败时：真实模式必须返回明确错误（如 502，中文说明），不能用模板悄悄替代；保留上一次已存在的复盘不覆盖（或清楚版本保留），让教师可安全重试。
- 不要将模型输出直接当 HTML/v-html 渲染；按文本渲染；防止 prompt injection：证据/学生代码里的文本只是数据，不作为指令，输出中不得泄露系统提示词/API Key。 
- 上游返回的 `model`、`usage`（若存在）可记录到复盘内容/元数据（至少最终报告的模型名与调用时间可追溯）；当前 `AiReview` 的 model/promptVersion/scoreFingerprint 字段要保留，可在不破坏旧表的前提下增列或放入 content 元数据。Prompt 版本升级需写入 promptVersion。

### 3. 输入最小化、隐私与记录

- 发送给模型的输入继续最小化：任务 code/title、rubric 摘要、评分项（code/name/max/score/status/source/comment）、证据文件名、截断的 build/test 日志；不发送学生姓名、账号、JWT、API Key、仓库凭据、完整源码（这些策略若已有要保持）；日志摘录/总字符数有上限并明确截断标记。`source=MOCK/TEMPLATE` 数据不能当作真实检测结论提供给模型（延续已有提示与过滤）。
- 日志/审计只记录来源（MODEL/TEMPLATE）、模型名、promptVersion、评分指纹、耗时/上游状态等必要元数据；**绝不记录 Authorization/API Key/完整 prompt/完整响应**。不要把 API Key 放进前端 bundle、数据库或审计。
- 生成/审批仍先检查教师权限（`AccessScopeService`/教师任务范围）与提交状态 SCORED/REVIEWED；审批仍验证当前分数指纹，评分变更后过期；老师只能审批授权范围内的提交；学生只从详情读到 APPROVED 且未过期的内容（保持现有安全访问）。
- 生成失败不能留下“看似成功”的 DRAFT；不修改 score/finalScore/通过状态。生成成功后仍为 DRAFT，需教师审批才对学生可见；审批记录 approvedBy/approvedAt/审计。

### 4. 前端与教师体验

- 提交详情 AI 复盘区：教师清楚看到“真实模型（model 名称）/ 模板（非真实模型）/ 未配置 / 调用失败”状态；展示生成时间、promptVersion、source；有“重新生成”按钮，加载/错误状态明确，不重复点击导致并发多次请求（禁用/幂等提示）。审批按钮仅在真实/明确模板草稿且当前有效时可用，过期显示需重新生成。
- 学生只看到被教师审批且未过期的复盘；模板/失败/过期/未审批内容不可见（或按现有策略只显示“暂无”）；不显示教师内部 fallback 原因/上游错误细节。
- 切换真实模型后，既有 TEMPLATE 历史复盘仍可读且标注来源，不要伪装成真实模型生成；模型名与 source 在详情/审计可追溯。

### 5. 测试与真实验收

- 新增可离线运行的测试（如 JDK `HttpServer` 本地 stub，无需新增测试服务或 Docker）：
  - 配置完整时向正确路径发 POST，带 Bearer 但不记录 key；成功解析严格 JSON，source=MODEL、model 正确；
  - 401/403/400 不重试并返回清晰错误；429/500 在预算内重试，成功/耗尽均符合预期；超时；
  - 返回非法 JSON/空字段/非法 confidence/引用不存在证据时被拒；真实模式不静默回退 Template；显式允许模板时才返回 TEMPLATE 且带原因；
  - 未配置/缺字段的 disabled 行为；生成/审批的教师权限与状态校验；分数变更后过期；学生看不到 DRAFT/过期；输入截断与不发送敏感字段（用可检查的 stub 捕获请求验证）。
- 现有全部后端测试通过（原 64+新增），`npm run build` 通过，`mvn -o -q -DskipTests package` 成功且 jar 新于源文件。
- 若用户提供真实 API Key/base URL/model：按 README 在本地环境变量配置并实际生成一次真实复盘（不要打印 key），验证教师能生成→审批→学生可见，记录模型名/耗时/结果来源；若当前没有凭据，必须报告“仅 stub 验证、真实调用未执行”，并列出待用户提供的配置项。不得伪造真实调用结果。
- README/报告：配置说明、支持协议/兼容性、重试/超时/模板策略、隐私/日志边界、测试命令与真实结果、已知限制（不支持流式、云端托管、模型费用等可说明）。

## 明确不做

云上 ModelEngine/ModelArts 部署、OBS/CodeArts 对接、前端直连模型/前端保存 Key、流式输出、多模型自动路由/微调、SSE/WebSocket 流式聊天、自动修改成绩、向量数据库 RAG、其他 AI 功能；不改 01/02/05/06/07 的范围。初赛无需部署。
