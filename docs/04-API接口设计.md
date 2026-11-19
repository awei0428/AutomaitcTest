# 04 API 接口设计

## 1. 通用约定

前缀 `/api/v1`，JSON 请求与响应，字段使用 `camelCase`，时间为 ISO 8601 UTC。ID 在 JSON 中使用字符串，避免前端处理大整数精度问题；数据库仍使用 `BIGINT UNSIGNED`。分页参数 `page` 从 1 开始、`size` 默认 20 且最大 100；列表响应统一 `{ "items": [], "page": 1, "size": 20, "total": 0 }`。成功的单对象响应直接返回业务对象；创建返回 201，普通查询/修改返回 200；异步执行创建返回 202。

错误统一为 `{ "code": "VALIDATION_ERROR", "message": "...", "details": [] }`，不回显秘密和内部堆栈。主要状态：400 参数/Schema 错误，403 目标地址被策略拒绝，404 资源不存在，409 状态或版本冲突，422 模型输出不合格/用例规则无效，429 队列满，502/504 AI 或浏览器外部依赖失败，503 AI 未配置。请求必须限制正文长度。MVP 单操作者仅监听受信任的本机网络；公开部署前必须增加身份验证与 CSRF/CORS 策略。

## 2. 项目与 DOM API

基础工程已实现 `GET /api/v1/health`，返回 `{ "status": "UP" }`，用于前后端联通检查。阶段三已实现并真实验证下表中的项目创建、列表、详情、修改和归档 API；阶段四已实现 DOM 扫描与快照 API。当前项目 ID 以字符串返回，时间为 UTC ISO 8601。

| 方法 | 路径 | 请求参数 | 返回核心字段 | 用途 |
| --- | --- | --- | --- | --- |
| POST | `/projects` | body `{name, description?, baseUrl}` | 201 `{id,name,description,baseUrl,status,createdAt,updatedAt}` | 创建，后端严格校验 URL |
| GET | `/projects` | query `page,size,status?` | 分页项目摘要 | 项目列表 |
| GET | `/projects/{projectId}` | path ID | 项目详情，含最近扫描摘要 `domPagePath,domScannedAt` | 查看项目 |
| PUT | `/projects/{projectId}` | body `{name,description?,baseUrl}` | 更新后的项目 | 修改；变更 URL 后清除最近 DOM 快照，旧用例不可自动复用 |
| DELETE | `/projects/{projectId}` | path ID | 200 完整项目详情，`status:"ARCHIVED"` | 归档，不删历史 |
| POST | `/projects/{projectId}/dom-scans` | body `{pagePath}` | 200 `{pageUrl,pagePath,scannedAt,elements,truncated,totalElements,blockedRequests}` | 真实浏览器扫描并保存最新快照 |
| GET | `/projects/{projectId}/dom-snapshot` | path ID | 最近扫描响应；未扫描返回 404 | 查看元素列表 |

`pagePath` 必须以 `/` 开头，不能含协议、主机、反斜杠或 `..` 路径穿越；与基础 URL 合成后再次执行访问策略。项目改 URL 后，旧用例标记需要重新审核；执行器拒绝其 URL 与当前项目不一致的历史映射。

DOM 元素示例：`{ "elementId":"E001", "tagName":"input", "type":"text", "role":"textbox", "id":"username", "name":"username", "placeholder":null, "ariaLabel":null, "label":"Username", "text":null, "locatorCandidates":[{"strategy":"label","value":"Username","name":null,"verifiedUnique":true}] }`。`elements` 默认最多 200 条；元素还含同源 `href` 和限长 `options`。`blockedRequests` 是浏览器拦截的非白名单请求数。响应中的定位信息只是审核信息，后端执行仍以保存的映射和运行期校验为准。

## 3. 用例 API

阶段五已实现本节手工创建、列表、详情、修改、审核和归档 API，并以真实 MySQL 验证。`generate` API 和 OpenAI 兼容客户端已接入；未提供真实模型配置时返回 503，不保存用例。真实大模型返回与 Schema 校验仍待外部接口验证。

| 方法 | 路径 | 请求参数 | 返回核心字段 | 用途 |
| --- | --- | --- | --- | --- |
| POST | `/projects/{projectId}/cases/generate` | body `{requirementText,maxCases?}`；使用最近 DOM 快照 | 201 `{cases:[{id,title,status:"DRAFT",source:"AI",version}],validationWarnings:[]}` | 调用 AI、校验并保存草稿；失败时不保存伪用例 |
| POST | `/projects/{projectId}/cases` | body `{title,requirementText,pagePath,steps}`；元素映射取自同路径最新快照 | 201 用例详情 | 手工创建草稿 |
| GET | `/projects/{projectId}/cases` | query `page,size,status?` | 分页用例摘要 | 用例列表 |
| GET | `/cases/{caseId}` | path ID | `{id,projectId,title,requirementText,pagePath,elementMap,steps,source,status,version,...}` | 查看与编辑 |
| PUT | `/cases/{caseId}` | body `{title,requirementText,steps,version}` | 更新后的用例，版本加一，状态 `DRAFT` | 编辑并重新校验；乐观锁冲突 409 |
| POST | `/cases/{caseId}/approve` | body `{version}` | 用例详情，状态 `READY`、版本加一 | 人工审核后确认可执行 |
| DELETE | `/cases/{caseId}` | path ID | 200 `{id,status:"ARCHIVED"}` | 归档，不删历史 |

用例步骤的四个必有字段：`action`、`targetElementId`、`params`、`expected`。`goto`、`assertUrlContains` 的 `targetElementId` 必须是 `null`；`assertText` 可以是 `null`（全页）或已知元素 ID；其他元素级动作必须引用快照 ID。动作与参数约束：

| action | 必需 `params` | `expected` 核心要求 |
| --- | --- | --- |
| `goto` | `{path}` | `urlContains` 或 `none` |
| `click` | `{}` | `textVisible`、`urlContains`、`elementVisible` 或 `none` |
| `fill` | `{value}` 或 `{secretRef}` 二选一；密码框只能用 `TEST_SECRET_` 前缀的引用 | `fieldValue`（同值/同引用）或 `none` |
| `clear` | `{}` | `fieldValue`（空字符串）或 `none` |
| `selectOption` | `{value}` | `fieldValue` 或 `none` |
| `check` / `uncheck` | `{}` | `checked` / `unchecked` |
| `assertText` | `{value, match:"contains"|"exact"}` | `{kind:"textVisible",value}`，与参数一致 |
| `assertVisible` | `{}` | `{kind:"elementVisible",elementId}` |
| `assertUrlContains` | `{value}` | `{kind:"urlContains",value}` |
| `waitForVisible` | `{timeoutMs?}` | `{kind:"elementVisible",elementId}` |

所有动作只接受上述字段；`expected` 格式统一为 `{kind,value? / elementId?}`。`value` 的长度、`timeoutMs` 范围、最大步骤数由后端 Schema 限定。每条可执行用例至少有一个实际断言；点击后的 `none` 不构成通过依据。`goto.path` 必须位于项目允许的目标内。

## 4. 执行、报告与截图 API（已实现）

用户已允许暂缓模型配置，先完成真实执行和前后端联调。下列接口使用阶段六至八的实际实现；前述阶段一草案不再作为执行接口契约。

| 方法 | 路径 | 请求 | 返回 | 用途 |
| --- | --- | --- | --- | --- |
| POST | `/cases/{caseId}/runs` | 仅状态 `READY` 的用例 | 202 `RunResponse`，`Location` 指向任务 | 提交异步浏览器任务 |
| GET | `/runs/{runId}` | 任务 ID | `RunResponse` | 轮询状态 |
| GET | `/projects/{projectId}/runs` | `page,size` | 分页 `RunResponse` | 项目执行历史 |
| GET | `/runs/{runId}/report` | 任务 ID | `{run,summary,generatedAt,steps}`；执行中为 409 | 真实结果报告 |
| GET | `/runs/{runId}/screenshots/{name}` | 由报告给出的截图名 | `image/png`；不存在为 404 | 查看失败截图 |

`RunResponse` 为 `{id,projectId,caseId,caseVersion,status,passedCount,failedCount,failureReason,createdAt,startedAt,finishedAt}`，状态 `QUEUED/RUNNING/PASSED/FAILED`。`passedCount/failedCount` 仅统计已完成的步骤；浏览器启动失败或服务中断会使任务状态为 `FAILED`，但不虚增失败步骤。报告 `steps` 每项含 `stepIndex,action,targetElementId,status,durationMs,message,screenshotUrl,createdAt`。浏览器任务最多同时执行 2 个，等待队列最多 8 个；任务使用独立 Playwright、BrowserContext 和页面。执行前重新校验用例、元素映射、URL 白名单；每步重新验证 Locator 唯一性。步骤失败时停止后续步骤、保存截图并生成脱敏报告；服务重启后的未完成任务标为失败。报告计数由服务端真实执行产生。

## 5. 状态与边界

项目 `ACTIVE/ARCHIVED`，用例 `DRAFT/READY/ARCHIVED`，任务 `QUEUED/RUNNING/PASSED/FAILED`，已执行步骤 `PASSED/FAILED`。未执行的后续步骤不写入步骤表。排队时保存用例完整快照和版本到任务表；执行期间使用该快照。客户端不能提交报告状态和计数。第一版仅绑定本机 `127.0.0.1`；公网部署前需要身份认证等额外工作。真实 AI 生成调用仍待配置与验证。

## 6. 设置、MCP 和报告扩展（2026-11-17）

| 方法 | 路径 | 请求 | 返回与用途 |
| --- | --- | --- | --- |
| GET | `/api/v1/settings` | 无 | 设置视图，含模型 Key 是否已配置，不返回 Key |
| PUT | `/api/v1/settings` | `{aiBaseUrl,aiModel,apiKey?,clearApiKey,visionEnabled,maxCases,autoAiReport,reportTitle}` | 更新后设置视图；空 `apiKey` 保留旧值，`clearApiKey:true` 清除 |
| POST | `/api/v1/settings/verify-ai` | 无 | 使用已保存配置向兼容接口发送最小 JSON 请求，验证连通性；未配置为 503 |
| POST | `/api/v1/runs/{runId}/report/ai-analysis` | 无 | 完成的报告；调用配置模型生成并保存分析文字 |
| POST | `/api/v1/runs/{runId}/report/export?format=md|docx|pdf` | `{editedTitle?,editedAnalysis?}` | 下载对应文件；临时修改不回写报告 |
| POST | `/mcp` | MCP JSON-RPC，带 Bearer 令牌 | `initialize`、`tools/list`、`tools/call` 等；只读 Agent 工具 |

`GET /runs/{runId}/report` 现增加 `aiAnalysis` 和 `analysisStatus`。事实字段 `run`、`summary`、`steps` 仍来自浏览器执行。MCP 端点不使用 `/api/v1` 前缀，令牌在本机 `.env.local` 的 `MCP_TOKEN`，客户端须发送 `Accept: application/json, text/event-stream`。具体配置和安全边界见[设置与智能分析报告实施记录](14-设置与智能分析报告实施记录.md)。
# 2026-11-19 迭代接口补充

以下接口均位于 `/api/v1`。除 `/health`、`/auth/status`、`/auth/bootstrap`、`/auth/login` 外，接口要求有效的 `webtest_session` Cookie；写请求还须带 `X-Webtest-Request: 1`。权限不足返回 403，跨工作空间资源按 404 处理。原有项目、用例、扫描、任务、报告接口在此权限条件下继续使用。

| 方法 | 路径 | 请求 | 响应 / 用途 |
| --- | --- | --- | --- |
| GET | `/auth/status` | 无 | `{setupRequired,user,workspaces}`，判断初始化或登录状态 |
| POST | `/auth/bootstrap` | `{username,password,workspaceName}` | 创建首位管理员和默认空间，设置会话 Cookie；仅允许一次 |
| POST | `/auth/login` | `{username,password}` | 登录并设置会话 Cookie |
| POST | `/auth/logout` | 无 | 删除会话并清除 Cookie |
| GET | `/auth/workspaces` | 无 | 当前用户可访问的空间列表 |
| POST | `/auth/workspaces` | `{name}` | 管理员创建空间，自动加入该空间 |
| POST | `/auth/workspaces/{id}/switch` | 无 | 校验成员关系并切换当前会话空间 |
| GET | `/auth/users` | 无 | 管理员列出当前空间成员 |
| POST | `/auth/users` | `{username,password,role}`，`role=USER/ADMIN` | 管理员创建账号并加入当前空间 |
| POST | `/auth/mcp-token/rotate` | 无 | 返回一次性明文 `{token}`，旧令牌失效 |
| DELETE | `/auth/mcp-token` | 无 | 撤销当前用户和空间的令牌 |
| GET | `/target-allowlist` | 无 | 读取内置和管理员配置的站点来源 |
| POST | `/target-allowlist` | `{origin}`，公网 HTTPS 来源 | 管理员添加授权站点 |
| DELETE | `/target-allowlist` | `{origin}` | 管理员删除自定义来源 |
| GET | `/projects/{id}/dom-snapshots` | 无 | 返回 `{pagePath,scannedAt,totalElements,truncated}[]` |
| GET | `/projects/{id}/dom-snapshot` | 可选 `pagePath` | 返回指定路径或最近一次 DOM 快照 |
| POST | `/projects/{id}/cases/generate` | `{requirementText,maxCases,pagePath}` | 使用指定已保存快照生成待审核用例 |
| GET | `/projects`、`/projects/{id}/cases`、`/projects/{id}/runs` | `page` 从 1 起、`size` 为 1–100 | `{items,page,size,total}`，数据库真实分页 |
| GET | `/runs/{id}/report` | 无 | 新增 `projectName,caseTitle,pagePath,targetUrl`；步骤新增 `pageUrl,expectedSummary,actualSummary,failureStage`；分析状态含 `PENDING/RUNNING/READY/FAILED` |
| POST | `/runs/{id}/report/ai-analysis` | 无 | 异步提交人工重试，立即返回带 `PENDING` 状态的报告 |
| POST | `/runs/{id}/report/export?format=mdzip` | `{editedTitle,editedAnalysis}` | ZIP：`report.md` 和相对路径截图；原 `md/docx/pdf` 保留 |

`/mcp` 使用独立 Bearer 令牌，不接受 Web Cookie 代替。令牌与当前用户及空间绑定；工具仍为只读 `get_dom_snapshot`、`analyze_run`。MCP 请求需同时接受 `application/json` 与 `text/event-stream`。
