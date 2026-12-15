# 用例数据契约（Case Design）

## 顶层字段

| 字段 | 必填 | 说明 |
| --- | --- | --- |
| `title` | 是 | 1–150 字，清楚表达“场景 + 预期” |
| `requirementText` | 是 | 1–2000 字，写清前置条件、输入、预期 |
| `pagePath` | 是 | 起始页面路径（必须以 `/` 开头） |
| `additionalPages` | 否 | 跨页用例的后续页面，最多 2 个；跨页元素用 `P{n}_` 前缀 |
| `coverage` | 是 | 覆盖元数据，见下 |
| `testData` | 否 | 测试数据数组，与步骤里的 `secretRef` 对应 |
| `dataSets` | 否 | 数据驱动行数组；一条用例按多行数据重复执行 |
| `steps` | 是 | 1–30 步 |

## dataSets（数据驱动）

```json
"dataSets": [
  {"name": "密码5位", "values": {"RUN_INPUT_PASSWORD": "Aa1!!"}},
  {"name": "密码130位", "values": {"RUN_INPUT_PASSWORD": "Aa1!aaaa…"}}
]
```

- 每行执行一次，独立报告；键必须出现在步骤 `secretRef` 中；
- 行内未提供的变量回退 `testData` 默认值/模板；
- 最多 20 行；边界值、等价类最适合用数据行表达。

## testData

```json
{
  "ref": "RUN_INPUT_PASSWORD",
  "label": "密码（边界：maxLength+1）",
  "value": "aaaaaaaaaa…",
  "sensitive": true,
  "description": "按 maxLength=10 生成 11 位超长密码，验证长度校验"
}
```

| 字段 | 必填 | 说明 |
| --- | --- | --- |
| `ref` | 是 | `RUN_INPUT_` / `TEST_SECRET_` + 大写字母数字下划线 |
| `label` | 否 | 运行对话框中展示的名称 |
| `value` | 否 | 建议值；空字符串表示运行时人工填写 |
| `sensitive` | 否 | true 时前端按密码框显示 |
| `description` | 否 | 生成依据（等价类/边界/负向） |

规则：

- 每个 `secretRef` 都可以有一条 testData；不要求全部覆盖；
- `ref` 必须出现在步骤的 `secretRef` 中，否则校验失败；
- 值 ≤500 字；密码/令牌等敏感值标 `sensitive=true`；
- 真实账号密码无法凭空生成时，`value` 留空并在 description 说明；
- `value` 支持模板：`{{randomEmail}}`、`{{randomString:12}}`、`{{randomInt:min:max}}`、`{{uuid}}`、`{{timestamp}}`、`{{lastRun:用例ID:RUN_INPUT_X}}`；
- 模板在每次运行时解析一次，同一用例内复用同一值；跨用例取数使用 `lastRun`。

跨用例示例（注册 → 登录）：

```json
// 用例 A（注册）testData
{"ref":"RUN_INPUT_EMAIL","value":"{{randomEmail}}","description":"每次注册唯一邮箱"}
{"ref":"RUN_INPUT_PASSWORD","value":"{{randomString:16}}","sensitive":true}

// 用例 B（登录）testData
{"ref":"RUN_INPUT_EMAIL","value":"{{lastRun:41:RUN_INPUT_EMAIL}}","description":"取用例 41 最近一次注册邮箱"}
{"ref":"RUN_INPUT_PASSWORD","value":"{{lastRun:41:RUN_INPUT_PASSWORD}}","sensitive":true}
```

运行顺序：先 A，后 B。B 找不到 A 的历史数据时返回 `RUN_VARIABLE_MISSING`，需先运行 A。

## coverage 枚举

`caseType`：

| 值 | 含义 |
| --- | --- |
| `FUNCTIONAL` | 正向功能 |
| `NEGATIVE` | 负向/异常 |
| `BOUNDARY` | 边界 |
| `FLOW` | 多页业务流程 |
| `SECURITY` | 安全输入/权限 |
| `ACCESSIBILITY` | 无障碍 |
| `COMPATIBILITY` | 兼容性（标注待验证） |
| `USABILITY` | 可用性 |

`technique`：`EQUIVALENCE`、`BOUNDARY`、`DECISION_TABLE`、`STATE_TRANSITION`、`PAIRWISE`、`ERROR_GUESSING`、`CHECKLIST`、`SCENARIO`

`priority`：`P0`（冒烟/主流程）、`P1`（重要）、`P2`（一般）

`tags`：最多 10 个，小写短横线，如 `login`、`error-message`、`form-validation`。

## 步骤结构

```json
{"action": "click", "targetElementId": "E019", "params": {}, "expected": {"kind": "none"}}
```

| action | 目标元素 | params | expected.kind |
| --- | --- | --- | --- |
| `goto` | 无 | `{path}` | `none` / `urlContains` |
| `click` | 可点击元素 | `{}` | `none` / `textVisible` / `urlContains` / `elementVisible` |
| `fill` | 文本框 | `{value}` 或 `{secretRef}` | `none` / `fieldValue` |
| `clear` | 文本框 | `{}` | `none` / `fieldValue` |
| `selectOption` | select | `{value}` | `none` / `fieldValue` |
| `check` / `uncheck` | checkbox | `{}` | `checked` / `unchecked` |
| `assertText` | 可选 | `{value, match}` | `textVisible` |
| `assertVisible` | 元素 | `{}` | `elementVisible` |
| `assertUrlContains` | 无 | `{value}` | `urlContains` |
| `waitForVisible` | 元素 | `{timeoutMs?}` | `elementVisible` |

## 跨页规则

- 起始页元素 ID 为 `P1_E001`，第二页为 `P2_E001`，第三页为 `P3_E001`；
- 跳页必须显式 `goto`，且 `path` 必须在 `flowPages` 内；
- 元素只能在它所属页面使用（执行器会校验当前页面）；
- URL 断言必须有起始页或前面的 `goto` 支撑，不能猜“登录后自动跳账户中心”。

## 运行时数据

- 密码/账号/业务变量用 `secretRef`：`RUN_INPUT_EMAIL`、`RUN_INPUT_PASSWORD`、`RUN_INPUT_CUSTOMER_NAME`；
- `RUN_INPUT_` 由测试人员在执行前填写；
- 只有用户明确提供的 `TEST_SECRET_` 引用才允许使用；
- 不要把真实值写入 `params.value`。

## 断言选择

- 优先后端可观察的业务结果：错误文案、列表出现、状态文本；
- 其次 URL（前提是路径确定）；
- 避免断言“页面包含某个字”这种过宽条件；
- 失败信息要能区分“定位失败 / 动作失败 / 断言失败”。

## 反例（不要生成）

- 没有断言的用例；
- 步骤引用快照外的元素 ID；
- 密码明文；
- 多页但没有 goto；
- 断言“应该成功”但没有可观察标志；
- 猜测验证码、支付、删除生产数据。
