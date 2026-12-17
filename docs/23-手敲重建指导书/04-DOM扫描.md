# 04 DOM 扫描：把页面变成可操作的元素清单

> 本章目标：用 Playwright 打开被测页面，注入一段 JS 提取“可交互元素”，为每个元素生成多种定位方式，并用 Playwright 实际验证哪种定位唯一；同时理解目标站点白名单与 SSRF 防护。

## 4.1 先装 Playwright 浏览器

Maven 依赖已在第 1 章加入。浏览器本体要单独下载：

```powershell
cd backend
mvn -q exec:java '-Dexec.mainClass=com.microsoft.playwright.CLI' '-Dexec.args=install chromium'
```

Playwright Java 的典型用法：

```java
try (Playwright playwright = Playwright.create()) {
    Browser browser = playwright.chromium().launch();       // 默认无头
    BrowserContext context = browser.newContext();
    Page page = context.newPage();
    page.navigate("http://127.0.0.1:18088/login");
    // ... 操作
    context.close();
    browser.close();
}
```

## 4.2 扫描整体流程

```text
POST /projects/{id}/dom-scans { pagePath }
  1. 校验项目 ACTIVE、pagePath 合法、拼出 pageUrl（白名单）
  2. 用信号量限制并发（最多 2 个扫描）
  3. 新开 Chromium → 新 Context（禁 Service Worker、禁下载）
  4. context.route 拦截所有请求：只放行项目 origin，其余 abort（并计数）
  5. navigate（DOMCONTENTLOADED，15s）
  6. page.evaluate(DOM 提取脚本) → 原始元素列表
  7. 对每个元素逐个候选定位执行 count()，标 verifiedUnique
  8. 保存 JSON 到 page_snapshot（覆盖同项目同路径的快照）
  9. 返回快照 + 审计日志
```

为什么要新开浏览器而不是复用常驻浏览器？扫描是低频操作，隔离 Context 能保证 Cookie/缓存不串；出错时整个浏览器关闭，不留垃圾进程。

## 4.3 DOM 提取脚本（在页面里执行）

完整文件：`dom/DomExtractionScript.java`，内容是一段 Java 文本块里的 JS。核心逻辑：

```js
(() => {
  const maxElements = 200;
  const cut = (value, length) => {
    const text = String(value ?? '').replace(/\s+/g, ' ').trim();
    return text ? text.slice(0, length) : null;
  };
  const attr = (el, name) => cut(el.getAttribute(name), 160);
  const visible = (el) => {
    const style = getComputedStyle(el);
    return style.display !== 'none' && style.visibility !== 'hidden' &&
      el.getClientRects().length > 0;
  };
  const labelText = (el) => {
    if (el.labels?.length) return cut(Array.from(el.labels).map(x => x.innerText).join(' '), 160);
    const labelledBy = el.getAttribute('aria-labelledby');
    if (labelledBy) return cut(labelledBy.split(/\s+/)
      .map(id => document.getElementById(id)?.innerText).join(' '), 160);
    const label = el.closest('label');
    return label ? cut(label.innerText, 160) : null;
  };
  const implicitRole = (el) => {
    const tag = el.tagName.toLowerCase();
    if (tag === 'button') return 'button';
    if (tag === 'a') return 'link';
    if (tag === 'select') return 'combobox';
    if (tag === 'textarea') return 'textbox';
    if (tag === 'input') {
      const type = (el.getAttribute('type') || 'text').toLowerCase();
      if (type === 'checkbox') return 'checkbox';
      if (type === 'radio') return 'radio';
      if (['button', 'submit', 'reset'].includes(type)) return 'button';
      return 'textbox';
    }
    return null;
  };
  const cssPath = (el) => {
    const parts = [];
    let current = el;
    for (let depth = 0; current && depth < 8; depth++, current = current.parentElement) {
      if (current.id) { parts.unshift('#' + CSS.escape(current.id)); break; }
      const tag = current.tagName.toLowerCase();
      if (!current.parentElement) { parts.unshift(tag); break; }
      const siblings = Array.from(current.parentElement?.children || [])
        .filter(x => x.tagName === current.tagName);
      parts.unshift(tag + ':nth-of-type(' + (siblings.indexOf(current) + 1) + ')');
    }
    return parts.join(' > ');
  };
  const selectors = 'button,input,select,textarea,a[href],form,[role="button"],' +
    '[role="checkbox"],[role="link"],[role="textbox"],[role="combobox"]';
  const nodes = Array.from(document.querySelectorAll(selectors)).filter(visible);
  const elements = nodes.slice(0, maxElements).map((el, index) => {
    const tagName = el.tagName.toLowerCase();
    const role = attr(el, 'role') || implicitRole(el);
    const id = attr(el, 'id');
    const name = attr(el, 'name');
    const placeholder = attr(el, 'placeholder');
    const ariaLabel = attr(el, 'aria-label');
    const label = labelText(el);
    const text = cut(el.innerText, 160);
    // 候选定位：越靠前越稳定
    const candidates = [];
    const testId = attr(el, 'data-testid');
    if (testId) candidates.push({strategy: 'testId', value: testId});
    const accessibleName = ariaLabel || label ||
      (['button', 'a'].includes(tagName) ? text : null);
    if (role && accessibleName) candidates.push({strategy: 'role', value: role, name: accessibleName});
    if (label) candidates.push({strategy: 'label', value: label});
    if (placeholder) candidates.push({strategy: 'placeholder', value: placeholder});
    if (id) candidates.push({strategy: 'id', value: id});
    if (name) candidates.push({strategy: 'name', value: name});
    candidates.push({strategy: 'css', value: cssPath(el)});
    // 只记录同源链接路径，避免把外站 URL 写进用例
    let href = null;
    if (tagName === 'a') {
      try {
        const target = new URL(el.getAttribute('href'), location.href);
        if (target.origin === location.origin) href = cut(target.pathname, 512);
      } catch (_) {}
    }
    const options = tagName === 'select'
      ? Array.from(el.options).slice(0, 30).map(option => ({
          value: cut(option.value, 80), label: cut(option.textContent, 80)
        })) : [];
    return {
      elementId: 'E' + String(index + 1).padStart(3, '0'),
      tagName, type: attr(el, 'type'), role, id, name, placeholder, ariaLabel, label,
      text, href, options, locatorCandidates: candidates
    };
  });
  return {elements, totalElements: nodes.length, truncated: nodes.length > maxElements};
})()
```

**为什么最多 200 个元素？** 页面可能有上千个链接，全部交给模型会超 token；200 个足够覆盖表单类页面，超出时标记 `truncated`，前端会提示。

> 以上是页面里实际执行的 JS。放进 Java 文本块时，正则里的反斜杠要写成双反斜杠（例如 `\\s`），否则 Java 会先做转义。

**为什么元素 ID 是 `E001` 这种序号？** 页面上没有稳定业务主键；序号只在“本次快照”内有效，配合快照 JSON 一起存，用例只引用 `E001`。

## 4.4 定位候选与唯一性验证

候选策略优先级（越靠前越稳定）：

| 策略 | 生成条件 | 优点 | 风险 |
| --- | --- | --- | --- |
| `testId` | 有 `data-testid` | 最稳定，专为测试准备 | 业务页面通常没有 |
| `role` | 有 role + 可访问名 | 贴近用户语义（按钮文字） | 文案改了就失效 |
| `label` | 有关联 `<label>` | 表单字段首选 | 同样依赖文案 |
| `placeholder` | 有 placeholder | 简单 | 文案易变 |
| `id` | 有 id | 简单 | 可能重复/动态 |
| `name` | 有 name | 表单常见 | 可能重复 |
| `css` | 总有 | 兜底 | 最脆弱（结构变化失效） |

扫描结束后对每个候选**实际执行** `locator.count() == 1`：

```java
private boolean isUnique(Page page, LocatorCandidate candidate) {
    try {
        Locator locator = switch (candidate.strategy()) {
            case "testId" -> page.getByTestId(candidate.value());
            case "role" -> page.getByRole(
                AriaRole.valueOf(candidate.value().toUpperCase(Locale.ROOT)),
                new Page.GetByRoleOptions().setName(candidate.name()).setExact(true));
            case "label" -> page.getByLabel(candidate.value(), new Page.GetByLabelOptions().setExact(true));
            case "placeholder" -> page.getByPlaceholder(candidate.value(),
                new Page.GetByPlaceholderOptions().setExact(true));
            case "id" -> page.locator("[id=\"" + cssString(candidate.value()) + "\"]");
            case "name" -> page.locator("[name=\"" + cssString(candidate.value()) + "\"]");
            case "css" -> page.locator(candidate.value());
            default -> null;
        };
        return locator != null && locator.count() == 1;
    } catch (PlaywrightException | IllegalArgumentException exception) {
        return false;
    }
}
```

这一步是**整个项目的关键设计**：用例只允许操作“至少有一个唯一候选”的元素，执行时按候选顺序逐个尝试，第一个能唯一定位且标签名一致的才使用。这样页面轻微变化时，CSS 坏了但 role/label 还能救回来。

## 4.5 扫描服务核心

完整文件：`dom/DomScanService.java`。

```java
@Service
public class DomScanService {
    private static final Semaphore SCAN_SLOTS = new Semaphore(2);   // 同时最多 2 个扫描

    public DomScanResponse scan(long projectId, String pagePath) {
        ProjectResponse project = projectService.get(projectId);
        if (!project.status().equals("ACTIVE"))
            throw new ApiException(HttpStatus.CONFLICT, "PROJECT_ARCHIVED", "已归档项目不能扫描");
        String pageUrl = targetUrlPolicy.validatePagePath(project.baseUrl(), pagePath);
        if (!SCAN_SLOTS.tryAcquire())
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "SCAN_BUSY", "浏览器扫描任务已满");
        try {
            DomScanResponse response = scanInOwnBrowser(project, pagePath, pageUrl);
            audit.record("PAGE_SCAN", "PROJECT", projectId,
                "扫描页面 " + pagePath + "，识别 " + response.elements().size() + " 个元素");
            return response;
        } catch (PlaywrightException exception) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "BROWSER_SCAN_FAILED", "浏览器扫描失败");
        } finally {
            SCAN_SLOTS.release();
        }
    }
}
```

`scanInOwnBrowser` 里的三个关键点：

```java
// 1) 所有请求过白名单；被拦的请求计数，用于提示"页面没元素可能是因为资源被拦"
context.route("**/*", route -> {
    try {
        targetUrlPolicy.validateRequestUrl(route.request().url(), project.baseUrl());
        route.resume();
    } catch (ApiException exception) {
        blockedRequests.incrementAndGet();
        route.abort();
    }
});

// 2) 页面主文档必须真的 200，否则明确报错（而不是返回空快照）
private void navigate(Page page, String url, String baseUrl) {
    Response response = page.navigate(url, new Page.NavigateOptions()
        .setWaitUntil(WaitUntilState.DOMCONTENTLOADED).setTimeout(15_000));
    targetUrlPolicy.validateRequestUrl(page.url(), baseUrl);
    if (response == null || !response.ok())
        throw new ApiException(HttpStatus.BAD_GATEWAY, "DOM_DOCUMENT_FAILED",
            (response == null ? "没有收到主文档响应" : "主文档返回 HTTP " + response.status()) + "，无法读取页面");
}

// 3) 存快照（覆盖同项目同路径）
repository.saveDomSnapshot(Long.parseLong(projectId), pagePath,
    json.writeValueAsString(response), response.totalElements(), response.truncated());
```

另一个边界：如果提取到 0 个元素但拦截了请求，返回 `DOM_EMPTY_WITH_BLOCKED_REQUESTS` 并列出被拦的脚本域名——这个错误提示在真实使用中非常有用（页面是 JS 渲染，脚本被白名单拦了）。

## 4.6 目标站点白名单与 SSRF 防护

文件：`security/TargetUrlPolicy.java`。这是答辩很加分的一块：测试平台会“主动访问 URL”，如果允许任意 URL，就等于给了一个 SSRF 跳板（访问云元数据 169.254.169.254、内网 Redis 等）。

规则：

1. **只允许配置/管理员白名单里的 origin**（scheme+host+port）。
2. **本地地址**（localhost/127.0.0.1）必须是循环解析，且端口由白名单固定（`http://localhost:3306` 这种即使解析是回环也会被 origin 白名单拒绝）。
3. **公网地址**必须 `https`，DNS 解析后所有 IP 都不能是内网/回环/链路本地/组播等。
4. **页面路径**只允许 `/[A-Za-z0-9/_\-.]+`，拒绝 `..`、`//`、query、fragment、反斜杠。
5. **执行期再校验每个请求**：`context.route` 对每次导航/子请求都跑一遍 `validateRequestUrl`，并且要求 origin 与项目 `baseUrl` 完全一致（防止被 302 重定向到别的站点）。

核心片段：

```java
public String validateBaseUrl(String rawUrl) {
    String origin = parseOrigin(rawUrl, false);
    if (!allowedOrigins.contains(origin) && (jdbc == null || jdbc.queryForObject(
        "SELECT COUNT(*) FROM target_allowlist WHERE origin=?", Long.class, origin) == 0))
        throw forbidden();
    URI uri = URI.create(origin);
    String host = uri.getHost();
    if (host.equals("localhost") || host.equals("127.0.0.1")) {
        validateLocalHost(host);              // 必须解析到回环
    } else {
        if (!uri.getScheme().equals("https")) throw forbidden();
        validatePublicHost(host);             // 解析后不允许内网地址
    }
    return origin;
}

public String validatePagePath(String baseUrl, String pagePath) {
    String origin = validateBaseUrl(baseUrl);
    if (pagePath == null || pagePath.isBlank() || pagePath.length() > 512 ||
        !pagePath.startsWith("/") || pagePath.contains("//") || pagePath.contains("..") ||
        Arrays.stream(pagePath.split("/")).anyMatch(segment -> segment.equals(".")) ||
        !pagePath.matches("/[A-Za-z0-9/_\\-.]*"))
        throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "页面路径不合法");
    return origin + pagePath;
}
```

配套的单元测试（`TargetUrlPolicyTest`）会拦住这些输入：`http://169.254.169.254`、`http://localhost:3306`、`http://127.0.0.1:18088@169.254.169.254/latest/meta-data`、`//evil.com`、`/../login`、`/%2e%2e/login`、`/login?next=http://evil.com`。**安全代码一定要有测试**，否则重构时很容易被改穿。

## 4.7 快照结构与存储

```java
public record DomScanResponse(
    String pageUrl,
    String pagePath,
    Instant scannedAt,
    List<DomElement> elements,
    boolean truncated,
    int totalElements,
    int blockedRequests,
    List<String> flowPages      // 多页用例时记录本用例包含哪些页面
) {}
```

数据库 `page_snapshot` 以 `(project_id, page_path)` 为主键，JSON 存整份快照。项目表上还保留 `dom_page_path/dom_snapshot` 兼容字段（旧版本只有单页快照），新代码读 `page_snapshot`。

## 检查点

- [ ] 扫描 `http://127.0.0.1:18088/login` 能返回元素清单，输入框的 `locatorCandidates` 至少一个 `verifiedUnique=true`
- [ ] 把项目 `baseUrl` 改成 `http://localhost:9999`（不在白名单）会被拒绝
- [ ] 扫描一个不存在的路径（`/nope`）返回 `DOM_DOCUMENT_FAILED`，不是空快照
- [ ] 连续发起 3 个扫描请求，第 3 个返回 `SCAN_BUSY`（信号量=2）
- [ ] 数据库里 `page_snapshot.snapshot` 是完整 JSON，重新扫描同一路径会覆盖
- [ ] 你能解释为什么 `verifiedUnique` 必须在扫描时算，而不是执行时算

## 思考题

1. 为什么选择 `getByRole/getByLabel` 这类“可访问性定位”作为优先候选？它和 XPath 相比优缺点？
2. 如果页面是异步渲染，`DOMCONTENTLOADED` 后元素还没出来，你会怎么改？（提示：`waitForSelector`、`networkidle` 的代价）
3. 为什么要禁止 Service Worker 和下载？如果不禁止会有什么问题？
4. `TargetUrlPolicy` 对公网只允许 https，对本地允许 http，这个不对称的原因是什么？
5. 设计题：如何支持“同一站点不同环境（dev/staging）”而不用改代码？白名单表怎么配合？

下一章：[05 执行引擎](05-执行引擎.md)
