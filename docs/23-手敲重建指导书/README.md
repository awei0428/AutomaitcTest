# 从零手敲重建指导书

这份指导书用于**脱离 AI、自己一行一行把项目重新实现一遍**，从而真正理解这个毕设的技术细节。它不是 API 手册，而是一条“每一步都能运行、每章都有检查点”的重建路线。

## 项目一句话

WebTest 是一个**工作空间隔离**的 Web 自动化测试平台：用户在浏览器里建项目 → 用 Playwright 扫描页面得到结构化 DOM 快照 → 手工写或用大模型生成“步骤 JSON”（用例）→ 审核后由独立 Chromium 后台执行 → 记录每步结果、失败截图，生成事实报告并可选调用模型做分析；另提供 MCP 接口让外部 Agent 读取快照、校验并导入用例草稿。

## 技术栈（与仓库一致）

| 层 | 选型 | 说明 |
| --- | --- | --- |
| 前端 | React 19 + TypeScript + Vite 8 + Ant Design 6 | 单页工作台，`fetch` 封装，无状态管理库 |
| 后端 | Java 17 + Spring Boot 3.5 + Maven | 分层：Controller / Service / Repository |
| 数据库 | MySQL 8.0 + Flyway + `JdbcTemplate` | 不引 JPA，SQL 全部手写 |
| 浏览器自动化 | Playwright Java 1.64 + Chromium | DOM 扫描与用例执行 |
| 大模型 | OpenAI 兼容 Chat Completions | JSON Schema 约束输出，失败重试一次 |
| 文档导出 | Apache POI（Word）+ PDFBox（PDF） | 报告导出，ZIP 证据包 |
| 邮件 | Spring Boot Mail | 报告邮件（可选） |
| 部署 | Docker（MySQL / 被测站）+ Windows 启动脚本 | 本地一键启动 |

## 代码规模（真实数字，帮助你建立预期）

- 后端 Java：**62 个文件、约 5000 行**（含测试）
- 前端：**12 个文件、约 1300 行**
- 数据库迁移：**11 个 Flyway SQL**
- 核心业务文件集中在：

```text
backend/src/main/java/com/graduation/smartwebtest/
  api/         统一异常与健康检查（最小）
  auth/        会话、密码哈希、工作空间、权限
  project/     测试项目 CRUD 与分页
  casework/    用例模型、步骤 DSL、校验、AI 生成、模型客户端
  dom/         Playwright 页面扫描与 DOM 提取
  execution/   执行队列、浏览器动作引擎、报告分析与导出
  mcp/         MCP（JSON-RPC）工具通道
  settings/    模型/报告设置与凭据加密
  security/    目标站点白名单与 SSRF 防护
  audit/       管理员操作日志
  notify/      报告邮件与 SMTP 设置
frontend/src/
  api.ts       类型 + fetch 封装
  AuthGate.tsx 首次初始化/登录
  App.tsx      工作台主界面（视图、列表、对话框）
  StepEditor.tsx 步骤可视化编辑
  CaseAssistant.tsx AI 对话生成用例
  RunMonitor.tsx 执行进度轮询
  AuditLog.tsx / MailSettings.tsx
```

## 怎么用这份指导书

1. **不要一次读完**。按章节顺序做，每章末尾都有“检查点”，跑通了再进下一章。
2. **先建空仓库，再对照抄写**。建议新建一个干净目录（例如 `webtest-rebuild/`），不要直接改现在这个仓库；现有仓库用来对答案。
3. **每段代码先自己想 1 分钟再看**。比如“分页参数怎么校验”“失败截图怎么命名”，想完再对照。
4. 指导书里的代码**摘自本仓库**，为了篇幅做了删减，`// ...` 表示省略；每段都标注了完整文件路径，卡住时直接打开原文件。
5. 把每章末尾的**思考题**写进自己的笔记——答辩时老师问到“为什么这样设计”，答案基本都在这些思考题里。

## 三条学习路线

### 路线 A：3 天速通（先跑起来，建立全局观）

| 时间 | 内容 | 目标 |
| --- | --- | --- |
| 第 1 天 | 第 1 章 + 第 2 章 | 后端能启动、能登录、能建项目 |
| 第 2 天 | 第 3 章 + 第 4 章 | 用例 CRUD、DOM 扫描能扫出元素 |
| 第 3 天 | 第 5 章 + 第 7 章 | 能跑一条用例并在前端看到结果 |

### 路线 B：7 天系统重建（推荐，覆盖全部核心）

| 天 | 内容 | 产出 |
| --- | --- | --- |
| 1 | 第 1 章 | 后端/前端空壳可运行 |
| 2 | 第 2 章 | Flyway 表结构 + 登录/会话 |
| 3 | 第 3 章 | 项目与用例 CRUD、步骤校验 |
| 4 | 第 4 章 | Playwright 扫描与快照 |
| 5 | 第 5 章 | 执行引擎、进度、截图、报告 |
| 6 | 第 6 章 | AI 生成 + JSON Schema + MCP |
| 7 | 第 7、8 章 | 前端联调、测试、答辩准备 |

### 路线 C：答辩强化（已有代码，补理论）

直接读第 2、4、5、6、8 章的“设计解释”“思考题”“答辩问答”，配合原仓库 `docs/01`–`docs/22`。

## 章节地图

| 章节 | 文件 | 你将实现 |
| --- | --- | --- |
| 0 | 本文件 | 全局认识与计划 |
| 1 | [01-环境与骨架](01-环境与骨架.md) | Maven/Vite 工程、健康接口、前后端联通 |
| 2 | [02-数据库与认证](02-数据库与认证.md) | Flyway 表结构、JdbcTemplate、会话与权限 |
| 3 | [03-项目与用例](03-项目与用例.md) | 项目分页、用例模型、步骤 DSL 与校验 |
| 4 | [04-DOM扫描](04-DOM扫描.md) | Playwright 扫描、定位候选、SSRF 防护 |
| 5 | [05-执行引擎](05-执行引擎.md) | 执行队列、动作引擎、进度、失败截图 |
| 6 | [06-AI生成与报告](06-AI生成与报告.md) | Schema 约束生成、严格解析、报告分析、MCP |
| 7 | [07-前端工作台](07-前端工作台.md) | 登录门、工作台、步骤编辑器、进度轮询 |
| 8 | [08-测试与答辩](08-测试与答辩.md) | 单元测试、联调清单、答辩问答、自测题 |

## 重建时的目录约定

```text
webtest-rebuild/
  backend/
    pom.xml
    src/main/java/com/graduation/smartwebtest/...
    src/main/resources/application.yml
    src/main/resources/db/migration/V1__...sql
    src/main/resources/schema/generated-cases.schema.json
  frontend/
    package.json
    vite.config.ts
    index.html
    src/...
  .env.local            # 本机随机数据库凭据，不进 Git
```

## 没有逐行展开的部分（核心跑通后再补）

指导书优先覆盖“主链路”，以下模块属于增强功能，建议完成第 1–7 章后按源码自学（每个文件都不长，注释和错误码很完整）：

| 模块 | 文件 | 自学要点 |
| --- | --- | --- |
| 操作日志 | `audit/AuditService.java`、`audit/AuditController.java` | 记录失败不影响业务；查询按工作空间隔离；敏感参数不落日志 |
| 报告导出 | `execution/ReportExporter.java` | Markdown/Word/PDF/ZIP 四种格式；图片嵌入；文件流响应头 |
| 报告邮件 | `notify/ReportMailService.java`、`MailSettingsService.java` | SMTP 配置加密保存；发送状态机；失败不改变测试结论 |
| 邮箱找回密码 | `auth/PasswordResetService.java`、`PasswordResetCode.java`、`frontend/src/PasswordReset.tsx` | 验证码哈希、限流、防枚举、失败计数事务、SMTP 复用（见 [说明](../24-邮箱验证码找回密码.md)） |
| MCP 浏览器与 Skill | `mcp/McpBrowserService.java`、`mcp/McpController.java`、`skill/SkillService.java` | 平台 Playwright 会话、跨页上下文、测试规则 Skill、覆盖标签（见 [说明](../25-MCP浏览器与测试规则Skill.md)） |
| 测试数据自动填入 | `casework/CaseTestData.java`、`execution/RunService.java`、`frontend/src/App.tsx` | AI/MCP 生成边界值、用例级测试数据、运行预填与覆盖（见 [说明](../26-测试数据自动生成与运行填入.md)） |
| 动态数据与跨用例取数 | `casework/TestDataTemplates.java`、`execution/RunRepository.java` | `{{randomEmail}}` 等模板、`{{lastRun:用例ID:变量}}` 跨用例取数（见 [说明](../27-动态测试数据与跨用例取数.md)） |
| 规则化测试设计 | `casework/design/TestDesignPlanner.java`、`PairwiseGenerator.java` | 边界值、等价类、两两组合生成与覆盖矩阵（见 [说明](../28-规则化测试设计与覆盖矩阵.md)） |
| 数据驱动执行 | `casework/CaseDataSet.java`、`execution/RunService.java`、`RunRepository.java` | 一条用例多组数据、runGroup/数据行报告（见 [说明](../29-数据驱动执行.md)） |
| 测试场景 | `scenario/ScenarioService.java`、`ScenarioRunService.java` | 共享浏览器会话、RESET、阶段数据传递、场景报告（见 [说明](../30-测试场景共享会话与阶段编排.md)） |
| API 接口测试 | `api/ApiCaseService.java`、`ApiRunService.java` | HTTP 请求、变量、状态/JSON/耗时断言、接口报告（见 [说明](../31-API接口测试层.md)） |
| 风险分层/运维 | `execution/RunBatchService.java`、`AuthWebConfig.java`、`.github/workflows/ci.yml` | 冒烟/回归批次、只读角色、固定端口、CI、定时冒烟、Actuator（见 [说明](../32-生产化运维与风险分层.md)） |
| 项目管理/MCP 动态连接 | `project/ProjectService.java`、`mcp/McpController.java` | 隐藏/归档/恢复/软删除；令牌工作空间上下文、`resolve_project`、MCP 前移入口（见 [说明](../33-项目管理与MCP动态连接.md)） |
| 双视图与测试向导 | `guide/TestGuideService.java`、`TestGuideExporter.java`、`frontend/src/App.tsx` | 用例编号、列表/流程图视图、测试向导与 MD/Word/PDF 导出、报告测试数据（见 [说明](../34-双视图与测试向导.md)） |
| 前端日志/邮件页 | `frontend/src/AuditLog.tsx`、`MailSettings.tsx` | 分页筛选、管理员权限、表单校验 |
| 被测站部署 | `scripts/start-prestashop.ps1`、`prestashop.compose.yml` | Docker Compose、健康检查、首次安装 |
| 一键启动 | `scripts/start-all.ps1`、`scripts/dev-common.ps1` | 状态判定、端口选择、复用逻辑（可对照 [一键启动说明](../12-一键启动说明.md)） |

## 最终验收清单

全部勾选，说明你已经独立完成了一个可用版本：

- [ ] 空库启动后端，Flyway 自动建出 17 张表
- [ ] 首次打开前端出现“建立工作空间”，创建管理员后进入工作台
- [ ] 新建项目（`http://127.0.0.1:18088`），列表分页正常
- [ ] 扫描 `/login`，页面列出输入框/按钮，并标出唯一定位方式
- [ ] 手工新建用例：填写、点击、断言，状态为“待审核”
- [ ] 审核后执行，前端进度条走完，结果页有每步耗时与通过/失败
- [ ] 失败用例能看到失败截图、页面地址、预期/实际、失败阶段
- [ ] 报告可导出 Markdown / Word / PDF
- [ ] 配置模型后能生成用例草稿；模型输出格式错误时会自动纠正一次
- [ ] 用错端口、错误密码、越权访问时，接口返回明确错误码而不是 500
- [ ] 你能不看代码画出：登录时序、扫描时序、执行时序

## 常见坑（先记下来，能省很多时间）

1. **Java 必须 17**，Spring Boot 3.5 不支持 8/11；`mvn -v` 确认。
2. MySQL 连接串要加 `connectionTimeZone=UTC`，否则时区会差 8 小时。
3. 表里的时间统一用 `UTC_TIMESTAMP(3)` 写入，Java 用 `Instant` 读取，前端按本地时区显示。
4. 所有写接口都要带请求头 `X-Webtest-Request: 1`，否则会被 CSRF 防护拒绝。
5. Playwright 首次要装 Chromium：`mvn exec:java -Dexec.mainClass=com.microsoft.playwright.CLI -Dexec.args=install chromium`。
6. Windows 上 Docker 端口可能落在保留区间（如 3307–3406），换端口即可，本仓库启动脚本已自动处理。
7. 前端 Vite 开发服务器把 `/api` 代理到后端，后端端口通过 `VITE_WEBTEST_BACKEND_PORT` 注入。
8. AI 输出必须“先严格校验、后入库”；不要相信模型返回的 JSON（可能带注释、重复键、多余字段）。
9. 用例执行前必须再校验一次（步骤、元素、URL），因为用例可能被改过或页面已变化。
10. 任何用户输入（需求、页面文本）在提示词里都要声明为“不可信数据”，防止提示词注入。

## 和现有仓库的关系

- 指导书按“从零重建”组织，章节顺序与仓库现有分层一致，但**不要求**你一行不差地复制。
- 当你不确定某个字段/参数时，以仓库代码为准；本指导书已尽量给出完整片段。
- 想先跑通现有项目，见 [项目 README](../../README.md) 与 [一键启动说明](../12-一键启动说明.md)。
