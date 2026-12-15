# WebTest 测试设计 Skill 包

本目录是平台内置的测试规则 Skill，MCP Agent 通过 `get_skill` 读取，用户可在工作台“设置 → 测试规则 Skill”下载 zip。

## 内容

| 文件 | 作用 |
| --- | --- |
| `SKILL.md` | 入口：工作流、覆盖维度、质量闸门、输出契约 |
| `references/coverage-matrix.md` | 覆盖矩阵与测试设计方法 |
| `references/case-design.md` | 用例 JSON 契约、动作/断言/枚举、跨页规则 |
| `references/security-accessibility.md` | 安全输入、认证会话、无障碍检查 |
| `examples/cases.json` | 正向/负向/边界/跨页示例 |

## 使用方式

- MCP：先调用 `list_skills`，再调用 `get_skill("webtest-test-design")`，把返回的 `guide` 与 `references` 作为上下文，按要求生成用例；
- 平台：设置页下载 zip，解压查看；
- 版本：修改内容后运行 `scripts/build-test-skill.ps1` 重新打包 zip，并同步更新 `SKILL.md` 的版本号。

## 维护约定

- 规则必须能映射到平台支持的动作/断言，不写无法执行的步骤；
- 新增覆盖维度时同步更新 `coverage` 枚举和前端筛选；
- 不写入真实账号、Token、生产地址。
