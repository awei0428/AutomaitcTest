# 25 MCP 浏览器、测试规则 Skill 与跨页用例

## 目标

让 MCP Agent 不再只能“读平台扫描好的快照”，而是**直接控制测试平台的 Playwright** 打开、探索、读取页面；同时把测试覆盖规则沉淀成平台内置 Skill，供 Agent 生成高覆盖用例，并支持跨页用例的导入与导出。

## 1. MCP 浏览器（平台侧 Playwright）

Agent 通过 MCP 工具控制平台后端的 Playwright，而不是自己开浏览器。所有请求仍经过目标站点白名单与 SSRF 防护。

| 工具 | 作用 |
| --- | --- |
| `browser_open(projectId, pagePath)` | 打开页面，返回 `sessionId`、URL、标题、元素模型 |
| `browser_snapshot(sessionId)` | 重新读取当前页面元素（定位唯一性会重新验证） |
| `browser_act(sessionId, action, elementId?, value?, pagePath?, timeoutMs?)` | 探索动作：`click/fill/selectOption/check/uncheck/press/goto/wait` |
| `browser_close(sessionId)` | 关闭会话、释放浏览器 |
| `scan_page(projectId, pagePath)` | 一次性重新扫描并**保存**平台快照 |

会话约束：

- 最多 **2 个并发会话**，空闲 **10 分钟**自动关闭；
- 每个会话绑定打开它的工作空间，其他空间不能操作；
- 页面跳转通过 `context.route` 校验，只允许项目 origin；
- 会话存在内存中，后端重启后失效，需要重新 `browser_open`；
- 元素定位按扫描时的 `verifiedUnique` 候选顺序回退，标签名不一致会重新定位；
- 每次 `browser_act` 后返回最新元素列表，元素 ID 可能随页面变化，**动作前以最新返回为准**。

示例调用顺序：

```text
list_skills → get_skill("webtest-test-design")
browser_open(projectId=5, pagePath="/login")
browser_snapshot(sessionId)
browser_act(sessionId, action="press", value="Tab")
browser_act(sessionId, action="click", elementId="E020")
browser_close(sessionId)
```

## 2. 测试规则 Skill

平台内置 `webtest-test-design` Skill，源文件：

```text
backend/src/main/resources/skills/webtest-test-design/
  SKILL.md
  references/coverage-matrix.md
  references/case-design.md
  references/security-accessibility.md
  examples/cases.json
  README.md
```

打包文件：`backend/src/main/resources/skills/webtest-test-design.zip`，修改后运行：

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File scripts\build-test-skill.ps1
```

MCP 工具：

| 工具 | 作用 |
| --- | --- |
| `list_skills` | 返回 Skill 名称、版本、说明、下载地址 |
| `get_skill(name)` | 返回 `guide`、`references`、`examples` 全文，作为生成用例上下文 |

平台下载接口（需登录）：

```text
GET /api/v1/skills
GET /api/v1/skills/webtest-test-design.zip
```

工作台“设置 → 测试规则 Skill”显示下载按钮和 MCP 使用顺序。

Skill 内容覆盖：功能正向、表单校验（必填/类型/格式/长度/唯一性/空格）、负向与边界、业务规则组合（判定表）、多页流程（状态迁移）、权限、安全输入、无障碍、兼容性限制，以及用例 JSON 契约与质量闸门。

## 3. 覆盖元数据

V13 迁移给 `test_case` 增加：

```sql
case_type VARCHAR(32) NULL,
technique VARCHAR(40) NULL,
priority VARCHAR(8) NULL,
coverage_tags JSON NULL
```

用例 JSON 增加可选对象：

```json
"coverage": {
  "caseType": "NEGATIVE",
  "technique": "EQUIVALENCE",
  "priority": "P0",
  "tags": ["login", "error-message"]
}
```

枚举：

- `caseType`：`FUNCTIONAL/NEGATIVE/BOUNDARY/FLOW/SECURITY/ACCESSIBILITY/COMPATIBILITY/USABILITY`
- `technique`：`EQUIVALENCE/BOUNDARY/DECISION_TABLE/STATE_TRANSITION/PAIRWISE/ERROR_GUESSING/CHECKLIST/SCENARIO`
- `priority`：`P0/P1/P2`
- `tags`：最多 10 个，每个 ≤40 字

前端用例列表新增“覆盖”列，显示类型、优先级和标签。

## 4. 跨页用例与导出

跨页用例：

- `pagePath` 是起始页，`additionalPages` 最多 2 个；
- 平台把多页快照合并：起始页元素 `P1_E001`，第二页 `P2_E001`，第三页 `P3_E001`；
- 每页必须先扫描（`scan_page` 或工作台扫描）；
- `get_flow_context(projectId, pagePaths[])` 返回合并上下文（1–3 页），供 Agent 设计跨页步骤；
- 跨页步骤必须显式 `goto`，且 `path` 在 `flowPages` 内；
- `validate_case` 与 `import_case` 均接受 `additionalPages` 和 `coverage`。

导出（平台 → MCP/客户端）：

| 工具 | 作用 |
| --- | --- |
| `list_cases(projectId, page?, size?, status?)` | 分页导出用例摘要（含覆盖元数据） |
| `get_case(caseId)` | 导出完整用例 JSON（含跨页 `elementMap.flowPages`、步骤、覆盖） |
| `get_flow_context(projectId, pagePaths[])` | 导出多页合并上下文 |

## 5. 工具清单（32 个）

`list_skills`、`get_skill`、`list_projects`、`resolve_project`、`list_dom_snapshots`、`get_dom_snapshot`、`scan_page`、`browser_open`、`browser_snapshot`、`browser_act`、`browser_close`、`get_flow_context`、`list_cases`、`get_case`、`validate_case`、`import_case`、`get_run_variables`、`analyze_run`、`design_cases`、`get_coverage`、`list_scenarios`、`create_scenario`、`run_scenario`、`get_scenario_report`、`list_api_cases`、`create_api_case`、`run_api_case`、`get_api_run`、`create_test_guide`、`list_test_guides`、`get_test_guide`、`export_test_guide`。

> `list_projects` 返回令牌所属工作空间的 `workspaceId/workspaceName/projects`；`resolve_project` 按名称/地址/页面路径动态解析项目，避免写死编号。

## 6. 验证记录（2026-12-12）

用临时 MCP Token 对项目 5（testshop）做端到端验证：

- 工具列表返回 16 个工具；
- `get_skill` 返回 guide（5296 字符）和 3 份参考文档；
- `browser_open` 打开 `http://127.0.0.1:18088/login`，读取 41 个元素，标题 Login；
- `browser_act press Tab` 成功并返回最新元素；
- `scan_page` 重新扫描并保存 41 个元素；
- `get_flow_context(/login,/registration)` 合并 90 个元素，元素前缀正确；
- 用 `P2_E001` 组装跨页用例，`validate_case` 通过，`import_case` 生成 MCP 草稿（id=42，coverage FLOW/P1）；
- `get_case` 返回 `flowPages=/login,/registration`、3 步、tags；
- `list_cases` 分页导出成功；
- 登录后 `/api/v1/skills` 返回 1 个 Skill，zip 下载 10289 字节；
- 测试账号与用例已清理。

## 7. 限制与后续

- MCP 浏览器目前不返回截图（元素/URL/标题足够分析；截图可作为后续资源工具）；
- 仅 Chromium；多浏览器/响应式需要后续扩展；
- 会话在内存，重启丢失；会话上限 2，未做按工作空间配额；
- `browser_act` 点击打开新标签页时仍读取原页面，需要在后续版本支持 tab 切换；
- MCP 不提供执行入口（执行仍在工作台，避免 Agent 直接触发浏览器测试）；
- Skill 为内置版本，管理员上传/多 Skill 管理可后续实现。
