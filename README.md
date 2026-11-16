# 基于大语言模型与 DOM 结构分析的 Web 应用智能自动化测试系统

当前状态：**阶段一设计文档已完成，尚无业务代码，也未发布系统版本**。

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

## 当前环境摘要（2026-11-16）

工作区起初为空；Java 17.0.17、Maven 3.9.6、Node.js 24.7.0、npm 11.6.1、MySQL 客户端/服务端 8.0.42、Git 2.54.0 可用。MySQL80 服务运行，127.0.0.1:3306 可连接，但未验证数据库登录。Docker 命令不可用。详见[阶段计划](docs/05-开发阶段计划.md)。

## 源码与密钥

阶段一只有根目录 `README.md` 和 `docs/`。后续源码目录以阶段二实际工程为准。API Key、数据库密码、登录凭证等仅由环境变量或本地忽略的配置文件提供，不提交到 Git。
