# 基于大语言模型与 DOM 结构分析的 Web 应用智能自动化测试系统

当前状态：**阶段一至阶段四已完成；阶段五已完成不依赖外部模型的部分，真实 AI 调用待验证。尚未发布测试平台正式版本。** 项目管理、DOM 扫描及结构化用例审核 API 已连接真实 MySQL 8.0 和 Playwright Chromium；测试执行和报告等模块尚未开发。

本仓库用于毕业设计项目。平台与被测网站是两个独立应用；第一版计划以本地部署的 [The Internet](https://github.com/saucelabs/the-internet) 作为被测对象，上游源码不纳入本仓库，也不修改上游代码。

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

## 固定技术栈

前端 React、TypeScript、Vite、Ant Design；后端 Java 17、Spring Boot 3、Maven；MySQL 8.0；Playwright Java + Chromium；可配置 OpenAI 兼容大模型 API；Git。

当前已落地 `frontend/` 的 React + TypeScript + Vite + Ant Design 基础工程，以及 `backend/` 的 Java 17 + Spring Boot 3 + Maven、Spring JDBC、Flyway、MySQL 8.0 项目管理与用例管理模块、Playwright Java + Chromium DOM 扫描模块。OpenAI 兼容客户端已实现，但缺少真实 API 配置与调用验证。

## 被测网站

The Internet 的上游源码单独检出在 `D:\Codex-items\the-internet-demo`，固定构建提交 `dd692f41b39503a8355693d6ce1c49a67955f19b`，**不属于本平台仓库**。Docker 镜像 `the-internet:dd692f4`，容器 `the-internet-demo`，仅绑定本机 `127.0.0.1:5000`。访问 [http://localhost:5000](http://localhost:5000)。重新开机后如容器未运行，执行 `docker start the-internet-demo`。完整构建及验证记录见[阶段二实施记录](docs/06-阶段二实施记录.md)。

## 当前工程启动与验证

先安装并启动 Docker Desktop，确保 The Internet 容器可用。项目 MySQL 使用独立容器，绑定本机 3307，不更改已有的 3306 服务。首次使用阶段四扫描功能前，进入 `backend/` 安装 Playwright 的 Chromium：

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

首次运行会生成仅供本机使用的 `.env.local`，含随机数据库凭据；该文件已被 Git 忽略，**不要上传或分享**。后端在 `http://127.0.0.1:8080` 启动，Flyway 自动执行 `V1__create_test_project.sql`。`GET /api/v1/health` 返回 `{"status":"UP"}`。另开终端：

```powershell
cd frontend
npm install
npm run build
npm run dev
```

前端默认使用 `http://127.0.0.1:5173`，若端口被占用 Vite 会显示实际端口。开发服务器把 `/api` 转发到后端。当前页面仅展示真实健康检查状态；项目管理和 DOM 扫描 API 已实现，前端业务页面计划在阶段七开发。接口见 [API 设计](docs/04-API接口设计.md)。

阶段五的手工用例、编辑和审核 API 已可用。若要调用真实大模型，在**仅供本机使用且 Git 忽略的** `.env.local` 中增加 `AI_BASE_URL`（例如兼容接口的 `/v1` 基址）、`AI_MODEL`、`AI_API_KEY` 三项，并重启后端。不要在聊天、截图或仓库中分享 Key。未配置时生成 API 返回 `503 AI_NOT_CONFIGURED`，不会创建伪用例。

## 当前环境摘要（2026-11-16）

工作区起初为空；Java 17.0.17、Maven 3.9.6、Node.js 24.7.0、npm 11.6.1、MySQL 客户端/服务端 8.0.42、Git 2.54.0 可用。MySQL80 服务运行，127.0.0.1:3306 可连接，但未验证数据库登录。Docker 命令不可用。详见[阶段计划](docs/05-开发阶段计划.md)。

## 源码与密钥

`backend/src/main/java` 是后端入口、项目、DOM、用例模块和 URL 策略；`backend/src/main/resources/db/migration` 是数据库迁移，`schema/` 是模型输出 JSON Schema；`frontend/src` 是前端入口与页面；`scripts/` 是本地开发启动脚本；`docs/` 是设计和实施记录。阅读顺序：先读设计与阶段记录，再读 `backend/pom.xml`、`SmartWebTestApplication.java`、数据库迁移、`project/`、`security/`、`dom/`、`casework/`，最后读 `frontend/package.json`、`src/main.tsx` 与 `src/App.tsx`。API Key、数据库密码、登录凭证等仅由环境变量或本地忽略的配置文件提供，不提交到 Git。

私有源码仓库：[awei0428/AutomaitcTest](https://github.com/awei0428/AutomaitcTest)。每个经过验证的稳定检查点提交并推送；提交记录是版本依据，不把未完成阶段称作正式发布。
