# 33 项目管理与 MCP 动态连接

## 一、问题原因

### 1. 项目管理缺失

后端只有“归档”接口，且入口只出现在项目编辑弹窗里；项目卡片没有管理菜单，没有隐藏、恢复、删除能力。列表默认也没有隐藏/删除过滤。

### 2. MCP 数据看起来“写死”

MCP 令牌本身是**按工作空间**存储的（`mcp_access_token.workspace_id`），`list_projects` 也按令牌工作空间查询。问题出在：

- 新建工作空间后，仍复用旧工作空间的令牌，所以 MCP 返回旧空间项目；
- 前端生成的 Agent 指令把 `项目编号：<id>` 写死，Agent 直接使用历史编号；
- 没有“按名称/地址解析项目”的工具，Agent 只能猜编号。

这不是 SQL 写死，而是**令牌上下文 + 提示词硬编码 + 缺少动态解析工具**共同导致。

### 3. MCP 入口太深

MCP 地址、令牌、Agent 指令只放在“设置”页，用例页没有入口。

## 二、项目管理

V22：

- `test_project.hidden`：隐藏标记；
- `test_project.deleted_at`：软删除时间。

接口：

```text
GET    /api/v1/projects?includeHidden=false
POST   /api/v1/projects/{id}/archive
POST   /api/v1/projects/{id}/restore
PUT    /api/v1/projects/{id}/visibility   {"hidden":true}
DELETE /api/v1/projects/{id}              # 软删除
```

行为：

- **归档**：状态变 `ARCHIVED`，仍可在列表看到并恢复；
- **隐藏**：默认列表不显示，勾选“显示隐藏项目”可见；
- **删除**：软删除，默认列表与详情均不可见；用例/报告数据保留，便于审计追溯；
- 项目卡片直接提供“管理 / 归档或恢复 / 隐藏或显示 / 删除”按钮；
- MCP 的 `list_projects` 只返回当前空间 `ACTIVE`、未隐藏、未删除的项目。

## 三、MCP 动态连接

### 令牌上下文

- 令牌只在生成时所属工作空间有效；
- 切换工作空间后必须在当前空间的“MCP 通道”重新生成/轮换令牌；
- 不再把项目编号写进 Agent 指令。

### `list_projects` 返回工作空间上下文

```json
{
  "workspaceId": 2,
  "workspaceName": "项目演示空间",
  "projects": [{"id": "6", "name": "演示项目", "baseUrl": "http://127.0.0.1:18088"}]
}
```

### 新增 `resolve_project`

```json
{"name":"演示项目","baseUrl":"127.0.0.1:18088","pagePath":"/login"}
```

按名称/地址/已扫描页面在**当前令牌工作空间**内解析项目，返回 `matches`。Agent 不再需要历史编号。

### 新的 Agent 指令

不再包含 `项目编号：N`，改为：

1. 确认当前工作空间名称；
2. 调 `list_projects` 核对 `workspaceName`；
3. 调 `resolve_project` 或按名称/地址匹配项目；
4. 使用返回的 `projectId`。

## 四、MCP 入口前移

用例页新增 **“MCP 通道”** 按钮，直接打开：

- 当前工作空间；
- MCP 地址；
- 目标项目与起始页面；
- 生成/轮换/撤销令牌；
- 复制 Agent 指令。

设置页保留原入口，不再需要“设置 → 找 MCP”。

## 五、验证记录（2026-12-14）

- 临时项目：
  - 隐藏后默认列表 0 条，`includeHidden=true` 1 条；
  - 归档 → 恢复成功；
  - 删除后详情返回 **404**；
- 新建独立工作空间与项目，并为 Administrator 生成该空间令牌：
  - MCP `list_projects` 返回工作空间名、项目数 **1**，只看到新空间项目；
  - `resolve_project` 按名称命中新空间项目；
  - MCP 工具总数当时为 **28**（加入测试向导后当前为 **32**）；
- 临时数据已清理。

## 六、使用注意

- 切换工作空间后，先打开用例页“MCP 通道”重新生成令牌；
- 如果 Agent 报 `workspaceName` 与界面不一致，说明客户端令牌属于旧空间，不要继续导入；
- 删除是软删除，界面不可撤销；如需恢复需要数据库/后续管理端支持。
