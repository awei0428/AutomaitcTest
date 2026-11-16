# 基于大语言模型与 DOM 结构分析的 Web 应用智能自动化测试系统

当前状态：**阶段一设计文档已完成；阶段二基础工程已建立并验证，The Internet 本地部署仍待验证。尚未发布系统版本。** Docker Desktop 已安装，但 Windows 虚拟机相关功能启用后需要重启，当前 Docker 引擎尚未运行。

本仓库用于毕业设计项目。平台与被测网站是两个独立应用；第一版计划以本地部署的 [The Internet](https://github.com/saucelabs/the-internet) 作为被测对象，上游源码不纳入本仓库，也不修改上游代码。

## 设计文档

建议按以下顺序阅读：

1. [项目需求说明](docs/01-项目需求说明.md)
2. [系统技术架构](docs/02-系统技术架构.md)
3. [数据库设计](docs/03-数据库设计.md)
4. [API 接口设计](docs/04-API接口设计.md)
5. [开发阶段计划](docs/05-开发阶段计划.md)

## 固定技术栈

前端 React、TypeScript、Vite、Ant Design；后端 Java 17、Spring Boot 3、Maven；MySQL 8.0；Playwright Java + Chromium；可配置 OpenAI 兼容大模型 API；Git。

当前已落地 `frontend/` 的 React + TypeScript + Vite + Ant Design 基础工程，以及 `backend/` 的 Java 17 + Spring Boot 3 + Maven 基础工程。MySQL、Playwright 和 AI 模块将在后续阶段接入。

## 当前工程启动与验证

```powershell
cd backend
mvn test
mvn spring-boot:run
```

后端在 `http://127.0.0.1:8080` 启动，`GET /api/v1/health` 返回 `{"status":"UP"}`。另开终端：

```powershell
cd frontend
npm install
npm run build
npm run dev
```

前端默认使用 `http://127.0.0.1:5173`，若端口被占用 Vite 会显示实际端口。开发服务器把 `/api` 转发到后端。当前页面仅展示真实健康检查状态，尚无项目管理等业务功能。

## 当前环境摘要（2026-11-16）

工作区起初为空；Java 17.0.17、Maven 3.9.6、Node.js 24.7.0、npm 11.6.1、MySQL 客户端/服务端 8.0.42、Git 2.54.0 可用。MySQL80 服务运行，127.0.0.1:3306 可连接，但未验证数据库登录。Docker 命令不可用。详见[阶段计划](docs/05-开发阶段计划.md)。

## 源码与密钥

`backend/src/main/java` 是后端入口与 API；`backend/src/main/resources` 是运行配置；`frontend/src` 是前端入口与页面；`docs/` 是设计和实施记录。阅读顺序：先读上述设计文档，再读 `backend/pom.xml` 与 `SmartWebTestApplication.java`，最后读 `frontend/package.json`、`src/main.tsx` 与 `src/App.tsx`。API Key、数据库密码、登录凭证等仅由环境变量或本地忽略的配置文件提供，不提交到 Git。

私有源码仓库：[awei0428/AutomaitcTest](https://github.com/awei0428/AutomaitcTest)。每个经过验证的稳定检查点提交并推送；提交记录是版本依据，不把未完成阶段称作正式发布。
