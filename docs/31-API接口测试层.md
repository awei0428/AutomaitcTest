# 31 API 接口测试层

## 目标

补上正式测试的第二层：**异常/边界走接口层**。不经过浏览器，直接发 HTTP 请求，校验状态码、响应体、JSON 路径、响应头与耗时。

## 数据模型（V19）

- `api_case`：项目下的接口用例（方法、路径、请求头、查询参数、请求体、断言、变量）；
- `api_run`：执行记录（HTTP 状态、耗时、请求快照、响应头/体、断言结果、通过/失败数）。

## 请求

- 方法：`GET/POST/PUT/PATCH/DELETE/HEAD/OPTIONS`；
- 路径必须以 `/` 开头，不能是绝对 URL、不能包含 `..`；
- 目标地址仍受项目 `baseUrl` 与目标白名单限制（防 SSRF）；
- 请求头禁止 `Host/Content-Length/Connection/Transfer-Encoding/Upgrade/Expect`；
- 请求体 ≤200KB，响应体保存截断到 500KB；
- 超时：连接 10s、请求 30s；不跟随重定向。

## 变量与鉴权

```json
[{"ref":"API_VAR_TOKEN","value":"{{randomString:16}}","sensitive":true}]
```

- 变量名 `API_VAR_XXX`；
- 值支持 `{{randomEmail}}/{{randomString:n}}/{{uuid}}/{{timestamp}}/{{randomInt:a:b}}`；
- 在路径/请求头/查询/请求体中用 `{{API_VAR_TOKEN}}` 引用；
- 鉴权通过请求头表达，例如 `Authorization: Bearer {{API_VAR_TOKEN}}`；
- 未声明变量会在发送前失败。

## 断言

| 类型 | 说明 |
| --- | --- |
| `STATUS_EQUALS` | HTTP 状态码等于期望 |
| `STATUS_2XX` | HTTP 状态码为 2xx |
| `BODY_CONTAINS` | 响应体包含文本 |
| `JSON_PATH_EQUALS` | JSON 路径值等于期望（`$.data.id`、`$.items[0].name`） |
| `JSON_PATH_EXISTS` | JSON 路径存在且非 null |
| `HEADER_EQUALS` | 响应头等于期望 |
| `RESPONSE_TIME_LT` | 耗时小于期望毫秒 |

未配置断言时默认执行 `STATUS_2XX`。

## 数据清理

每个接口用例可配置一个可选清理请求（主请求与断言之后执行）：

```json
"cleanup": {
  "method": "DELETE",
  "path": "/api/orders/{{API_VAR_ID}}",
  "headers": {"Authorization": "Bearer {{API_VAR_TOKEN}}"},
  "query": {},
  "body": null
}
```

- 与主请求共用变量解析与目标白名单；
- 清理请求返回非 2xx 或异常时，运行标记为 `FAILED`；
- 报告中单独记录 `cleanupResult`（HTTP 状态/错误）；
- 适用于创建订单/用户后删除测试数据。

## 接口

```text
GET    /api/v1/projects/{id}/api-cases
POST   /api/v1/projects/{id}/api-cases
GET    /api/v1/api-cases/{id}
PUT    /api/v1/api-cases/{id}
DELETE /api/v1/api-cases/{id}
POST   /api/v1/api-cases/{id}/runs
GET    /api/v1/api-runs/{id}
GET    /api/v1/projects/{id}/api-runs
```

## 前端

- 侧栏新增“接口测试”；
- 列表、创建/编辑（方法、路径、请求头/查询/请求体、断言/变量 JSON）、运行、归档；
- 执行报告：HTTP 状态、耗时、断言明细、响应体预览。

## MCP 工具（总数 32）

| 工具 | 作用 |
| --- | --- |
| `list_api_cases` | 列出接口用例 |
| `create_api_case` | 创建接口用例（含断言/变量） |
| `run_api_case` | 启动接口执行 |
| `get_api_run` | 读取执行报告 |

## 验证记录（2026-12-14）

- V19 迁移成功；
- `GET /login`（项目 testshop，`http://127.0.0.1:18088`）：
  - 断言 `STATUS_EQUALS 200`、`BODY_CONTAINS "Sign in"`、`RESPONSE_TIME_LT 5000`；
  - 结果 **PASSED，3/3 断言，HTTP 200，128ms**；
- 错误断言 `STATUS_EQUALS 201`：**FAILED，1 条失败**；
- 清理请求 `GET /login`：**PASSED，cleanupHttp=200**；
- 清理请求 `GET /definitely-missing-404`：**FAILED，cleanupHttp=404**，报告记录清理错误；
- 接口运行历史返回 2 条；
- 用例、运行、临时账号已清理。

## 限制

- 暂不支持多步骤接口链路/前置脚本/后置清理（每个用例一个请求）；
- 暂不支持文件上传、multipart、证书、代理；
- 变量值目前不支持互相引用；
- 执行串行队列 2，无取消接口；
- JSON 路径解析为轻量实现，不覆盖过滤表达式/通配符。
