# 基于大语言模型与 DOM 结构分析的 Web 应用智能自动化测试系统

当前状态：**浏览器扫描、手工用例、执行、工作台和事实报告已在本机验证；V2/V3/V4 迭代已完成账号/工作空间、站点白名单、多页面快照、服务端分页、异步 AI 报告、失败证据与离线证据包、对话式用例助手、用例删除、失败现场保留、管理员操作日志和 SMTP 报告邮件。真实模型 API 已在本机配置并用于生成验证；真实外网 SMTP 尚未验证；公网授权站点的安全边界仍需专项测试；尚未发布正式版本。**

本仓库用于毕业设计项目。平台与被测网站是两个独立应用；第一版计划以本地部署的 [PrestaShop](https://github.com/PrestaShop/PrestaShop) 作为被测对象，上游源码不纳入本仓库，也不修改上游代码。

## 设计文档

建议按以下顺序阅读：

1. [项目需求说明](docs/01-项目需求说明.md)
2. [系统技术架构](docs/02-系统技术架构.md)
3. [数据库设计](docs/03-数据库设计.md)
4. [API 接口设计](docs/04-API接口设计.md)
5. [开发阶段计划](docs/05-开发阶段计划.md)
6. [阶段二实施记录](docs/06-阶段二实施记录.md)
7. [阶段三实施记录](docs/07-阶段三实施记录.md)
8. [阶段四实施记录](docs/08-阶段四实施记录.md)
9. [阶段五实施记录](docs/09-阶段五实施记录.md)
10. [前后端与执行功能实施记录](docs/10-前后端与执行功能实施记录.md)
11. [系统测试与演示指南](docs/11-系统测试与演示指南.md)
12. [一键启动说明](docs/12-一键启动说明.md)
13. [双主题工作台设计](docs/13-双主题工作台设计.md)
14. [设置与智能分析报告实施记录](docs/14-设置与智能分析报告实施记录.md)
15. [修改意见版本迭代实施记录](docs/15-修改意见版本迭代实施记录.md)
16. [V2 迭代说明](docs/16-V2迭代说明.md)
17. [V3 迭代说明](docs/17-V3迭代说明.md)
18. [注册后登录流程](docs/18-注册后登录流程.md)
19. [可见运行与实时进度](docs/19-可见运行与实时进度.md)
20. [PrestaShop 答辩演示](docs/20-PrestaShop答辩演示.md)
21. [V4 迭代说明](docs/21-V4迭代说明.md)
22. [启动器状态检测与 MySQL 端口修复](docs/22-启动器状态检测与MySQL端口修复.md)
23. [从零手敲重建指导书](docs/23-手敲重建指导书/README.md)
24. [邮箱验证码找回密码](docs/24-邮箱验证码找回密码.md)
25. [MCP 浏览器、测试规则 Skill 与跨页用例](docs/25-MCP浏览器与测试规则Skill.md)
26. [测试数据自动生成与运行自动填入](docs/26-测试数据自动生成与运行填入.md)
27. [动态测试数据与跨用例取数](docs/27-动态测试数据与跨用例取数.md)
28. [规则化测试设计与覆盖矩阵](docs/28-规则化测试设计与覆盖矩阵.md)
29. [数据驱动执行](docs/29-数据驱动执行.md)
30. [测试场景（共享会话与阶段编排）](docs/30-测试场景共享会话与阶段编排.md)
31. [API 接口测试层](docs/31-API接口测试层.md)
32. [生产化运维与风险分层](docs/32-生产化运维与风险分层.md)
33. [项目管理与 MCP 动态连接](docs/33-项目管理与MCP动态连接.md)
34. [双视图与测试向导](docs/34-双视图与测试向导.md)

测试助手在等待模型时显示当前操作和已用时间。首轮建议格式异常或生成用例未通过结构及动作校验时，后台会尝试纠正一次，通过校验的用例才会进入审核列表。

## 固定技术栈

前端 React、TypeScript、Vite、Ant Design；后端 Java 17、Spring Boot 3、Maven；MySQL 8.0；Playwright Java + Chromium；可配置 OpenAI 兼容大模型 API；Git。

当前已落地 `frontend/` 的 React + TypeScript + Vite + Ant Design 工作台，以及 `backend/` 的 Java 17 + Spring Boot 3 + Maven、Spring JDBC、Flyway、MySQL 8.0 项目管理、用例管理、浏览器扫描、异步执行、设置、MCP 只读工具和报告模块。OpenAI 兼容客户端支持可选页面截图；Apache POI 与 PDFBox 用于 Word/PDF 导出。缺少真实模型 API 配置与调用验证。

## 被测网站

答辩业务场景使用独立部署的 [PrestaShop 9.2.1](https://github.com/PrestaShop/PrestaShop/releases/tag/9.2.1)。执行 `powershell.exe -NoProfile -ExecutionPolicy Bypass -File scripts/start-prestashop.ps1`，然后打开 [本地商城](http://127.0.0.1:18088)。脚本会自动选择 Windows 可绑定的端口并写入 `data/runtime/prestashop.port`（优先 18088，避免 8088 被保留端口占用），启动器与后端会自动读取该端口。启动和演示流程见 [PrestaShop 答辩演示](docs/20-PrestaShop答辩演示.md)。

## 当前工程启动与验证

本机 Windows 环境可直接双击项目根目录的 `start.cmd`，进入交互式菜单（一键启动 / 状态诊断 / 修复 MySQL / 停止服务 / 查看日志）。启动项会检查 Java 17、Maven、Node.js、npm、Docker，按真实状态恢复 MySQL，按需安装项目依赖与 Playwright Chromium，在后台启动前后端、等待健康检查，并打开平台页面。再次运行会复用已启动的本项目服务；日志、PID、端口记录保存在 Git 忽略的 `data/runtime/`。命令行验证可用 `powershell.exe -NoProfile -ExecutionPolicy Bypass -File scripts/start-all.ps1 -NoBrowser`，只做状态检查用 `-Action Diagnose`。详见[一键启动说明](docs/12-一键启动说明.md)。

先安装并启动 Docker Desktop，确保 PrestaShop 服务可用。项目 MySQL 使用独立容器，宿主机端口不再固定为 3307：脚本会检测 Windows 保留端口与占用情况，自动选择可绑定的本机端口并记录在 `data/runtime/mysql.port`，后端据此生成 `DB_URL`；不更改已有的 3306 服务。首次使用阶段四扫描功能前，进入 `backend/` 安装 Playwright 的 Chromium：

```powershell
cd backend
mvn -q exec:java '-Dexec.mainClass=com.microsoft.playwright.CLI' '-Dexec.args=install chromium'
cd ..
```

然后在项目根目录执行：

```powershell
.\scripts\setup-dev-mysql.ps1
.\scripts\run-backend.ps1
```

首次运行会生成仅供本机使用的 `.env.local`，含随机数据库凭据；该文件已被 Git 忽略，**不要上传或分享**。后端在 `http://127.0.0.1:9000` 启动，Flyway 自动执行数据库迁移。`GET /api/v1/health` 返回 `{"status":"UP"}`。首次打开平台须自行创建管理员与工作空间，后续账号由管理员在侧栏「成员管理」添加。另开终端：

```powershell
cd frontend
npm install
npm run build
npm run dev
```

一键启动会为前后端选择可用端口，并显示实际的工作台和 MCP 地址。开发服务器把 `/api` 转发到实际后端。单独运行 `npm run dev` 时，Vite 使用系统分配的前端端口，默认转发到 9000，也可用 `VITE_WEBTEST_BACKEND_PORT` 指定后端端口。选择项目、扫描页面、编写手工用例、保存、审核并执行，然后在“执行记录”查看真实报告。失败截图保存在本机 `backend/data/screenshots/`，已被 Git 忽略。接口见 [API 设计](docs/04-API接口设计.md)。

前端提供深色与浅色两套界面，顶部主题按钮可切换，浏览器会记住选择。管理员可管理目标站点白名单、成员、工作空间和操作日志；MCP 使用当前用户与工作空间的独立令牌。设置页可配置模型基址、模型名与 API Key、SMTP 邮件服务和个人报告邮箱；Key 与 SMTP 密码使用本机密钥加密，不在查询接口中回显。配置模型后，“测试用例”可用结构化 DOM 和可选页面截图生成待审核草稿，并支持单条或批量删除；“执行记录”提供事实报告、异步 AI 分析、临时编辑和 MD/Word/PDF/离线证据包导出，失败时可在可见运行中保留浏览器现场。测试完成后可按个人设置发送 HTML 报告邮件，普通成员可一键抄送管理员。详见[V4 迭代说明](docs/21-V4迭代说明.md)。

阶段五的手工用例、编辑和审核 API 已可用。若要调用真实大模型，可在设置页填入白名单内的兼容接口基址、模型名和 API Key；其他供应商主机须先在**仅供本机使用且 Git 忽略的** `.env.local` 中加入 `AI_ALLOWED_HOSTS` 并重启后端。也可继续通过本机环境变量提供 `AI_BASE_URL`、`AI_MODEL`、`AI_API_KEY`。不要在聊天、截图或仓库中分享 Key。未配置时生成 API 返回 `503 AI_NOT_CONFIGURED`，不会创建伪用例。

登录类用例的密码输入框使用 `TEST_SECRET_` 开头的环境变量引用。可在本机 `.env.local` 配置实际变量并重启后端；用例步骤只保存变量名，不保存密码。截图可能包含被测页面显示的敏感内容，仅保存在本机并已忽略提交。

## 当前环境摘要（2026-11-16）

工作区起初为空；Java 17.0.17、Maven 3.9.6、Node.js 24.7.0、npm 11.6.1、Git 2.54.0 可用。经用户授权安装 Docker Desktop 后，本地运行 MySQL 8.0.46 与 PrestaShop。详见[阶段二实施记录](docs/06-阶段二实施记录.md)。

## 源码与密钥

`backend/src/main/java` 是后端入口、账号权限、项目、DOM、用例、执行、设置、MCP 和 URL 策略；`backend/src/main/resources/db/migration` 是数据库迁移，`schema/` 是模型输出 JSON Schema；`frontend/src` 是前端入口、接口类型、步骤编辑器与工作台；`scripts/` 是本地开发启动脚本；`docs/` 是设计和实施记录。阅读顺序：先读设计与阶段记录，再读 `backend/pom.xml`、`SmartWebTestApplication.java`、数据库迁移、`auth/`、`project/`、`security/`、`dom/`、`settings/`、`casework/`、`execution/`、`mcp/`，最后读 `frontend/package.json`、`src/api.ts`、`src/AuthGate.tsx`、`src/StepEditor.tsx`、`src/App.tsx` 和 `src/style.css`。API Key、数据库密码、登录凭证等仅由环境变量或本地忽略的配置文件提供，不提交到 Git。

私有源码仓库：[awei0428/AutomaitcTest](https://github.com/awei0428/AutomaitcTest)。每个经过验证的稳定检查点提交并推送；提交记录是版本依据，不把未完成阶段称作正式发布。
