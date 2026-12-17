# 结构化日志与审计规范（实现说明）

## 1. 日志形态

后端通过 `JsonLogEncoder`（Logback ConsoleEncoder）输出**单行 JSON**，业务事件由 `StructuredLogger` 经 MDC 注入字段：

```json
{"timestamp":"2026-12-14T08:40:18.200Z","level":"WARN","service":"skillproof","env":"prod","traceId":"33dcadaa367c4ab6","requestId":"req-1797237618066","userId":"5","role":"STUDENT","event":"ACCESS_DENIED","action":"ACCESS","resource":"api","resourceId":"/api/submissions/6/review","method":"POST","path":"/api/submissions/6/review","clientIp":"127.0.0.*","logger":"skillproof.event","message":"access denied","detail":{"path":"/api/submissions/6/review","method":"POST"}}
```

字段：`timestamp`(ISO-8601) / `level` / `service` / `env` / `traceId` / `requestId` / `userId` / `role` / `event` / `action` / `resource` / `resourceId` / `method` / `path` / `clientIp` / `message` / `detail`。500 额外含 `errorClass` 与 `stackTop`（仅类名+栈帧，不含异常 message）。

## 2. 事件枚举

`AUTH_REGISTER`、`AUTH_LOGIN_SUCCESS`、`AUTH_LOGIN_FAILURE`、`AUTH_LOGOUT`、`SUBMISSION_CREATED`、`EVALUATION_STARTED`、`EVALUATION_COMPLETED`、`EVALUATION_FAILED`、`REVIEW_SUBMITTED`、`TASK_CREATED`、`TASK_PUBLISHED`、`ACCESS_DENIED`、`SERVER_ERROR`。

## 3. 脱敏

`LogSanitizer` 对进入日志/审计的 `detail` 做字段白名单与值掩码：

- 敏感字段直接置 `******`：password/passwd/pwd/passwordHash、token/accessToken/refreshToken/idToken、authorization、cookie/setCookie、secret/clientSecret、apiKey/accessKey/secretKey、sessionId、jwt、idCard、phone、email、bankCard
- 掩码规则：用户名 `2023****01`、IP `10.0.0.*`、手机号 `138****1234`、邮箱 `a***@example.com`、身份证 `110***********1234`
- `message` 额外替换 `Bearer xxx` → `Bearer ******`、邮箱、手机号
- **不记录完整请求体/响应体**；Auth DTO 不 `toString()`；前端无 `console.log(token/user)`
- 关闭 Spring Boot 自动生成密码日志（排除 `UserDetailsServiceAutoConfiguration` 并置 logger OFF）
- `org.springframework.security` 保持 INFO，生产 `show-sql=false`

## 4. 链路追踪

`RequestTraceFilter`（最高优先级）：读取 `X-Trace-Id` / `X-Request-Id`，缺省生成；写入 `RequestContext` 与 MDC；响应回写 `X-Trace-Id`；请求结束清理。`JwtAuthenticationFilter` 解析成功后写入 userId/role。

## 5. 审计表 `audit_log`

| 字段 | 说明 |
| --- | --- |
| id | 主键 |
| occurred_at | 发生时间 |
| actor_user_id / actor_role | 操作者 |
| action | CREATE / PUBLISH / REVIEW / LOGIN / REGISTER / LOGOUT / ACCESS |
| resource_type / resource_id | task / submission / user / api |
| result | SUCCESS / FAILURE / DENIED |
| trace_id | 链路 ID |
| client_ip | 已脱敏 IP |
| detail_json | 脱敏后的业务字段（如 fromScore/toScore/adjustmentCount） |

记录动作：登录成功/失败、注册、创建提交、教师复核改分、创建/发布任务、403 越权访问。查询接口：`GET /api/audit?page=&size=&action=&result=`（教师）。

## 6. 500 错误

`GlobalExceptionHandler` 记录 `event=SERVER_ERROR`，detail 仅 `errorCode/exceptionClass/traceId`，异常 message 不落日志；响应体返回 `traceId` 便于排查。业务 403（含越权复核）同样写入 `ACCESS_DENIED` 审计。