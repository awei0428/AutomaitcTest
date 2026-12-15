package com.graduation.smartwebtest.mcp;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.graduation.smartwebtest.api.ApiException;
import com.graduation.smartwebtest.auth.AuthContext;
import com.graduation.smartwebtest.dom.DomElement;
import com.graduation.smartwebtest.dom.DomExtractionScript;
import com.graduation.smartwebtest.dom.LocatorCandidate;
import com.graduation.smartwebtest.project.ProjectResponse;
import com.graduation.smartwebtest.project.ProjectService;
import com.graduation.smartwebtest.security.TargetUrlPolicy;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.PlaywrightException;
import com.microsoft.playwright.Response;
import com.microsoft.playwright.options.AriaRole;
import com.microsoft.playwright.options.LoadState;
import com.microsoft.playwright.options.ServiceWorkerPolicy;
import com.microsoft.playwright.options.WaitForSelectorState;
import com.microsoft.playwright.options.WaitUntilState;
import jakarta.annotation.PreDestroy;
import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * MCP 浏览器会话：由测试平台的 Playwright 打开页面，Agent 通过工具读取页面模型并执行
 * 点击/填写/跳转等白盒探索动作。所有请求仍经过目标站点白名单拦截，会话有并发与空闲上限。
 */
@Service
public class McpBrowserService {
    private static final int MAX_SESSIONS = 2;
    private static final long IDLE_SECONDS = 600;
    private static final int MAX_ELEMENTS = 200;

    private final ProjectService projects;
    private final TargetUrlPolicy policy;
    private final ObjectMapper json;
    private final Map<String, Session> sessions = new ConcurrentHashMap<>();

    public McpBrowserService(ProjectService projects, TargetUrlPolicy policy, ObjectMapper json) {
        this.projects = projects;
        this.policy = policy;
        this.json = json;
    }

    private static final class Session {
        final String id;
        final long workspaceId;
        final long projectId;
        final String baseUrl;
        final Playwright playwright;
        final Browser browser;
        final BrowserContext context;
        final Page page;
        final AtomicInteger blockedRequests;
        volatile List<DomElement> elements;
        volatile String pagePath;
        volatile Instant lastUsed;

        Session(String id, long workspaceId, long projectId, String baseUrl, Playwright playwright,
                Browser browser, BrowserContext context, Page page, AtomicInteger blockedRequests,
                List<DomElement> elements, String pagePath) {
            this.id = id;
            this.workspaceId = workspaceId;
            this.projectId = projectId;
            this.baseUrl = baseUrl;
            this.playwright = playwright;
            this.browser = browser;
            this.context = context;
            this.page = page;
            this.blockedRequests = blockedRequests;
            this.elements = elements;
            this.pagePath = pagePath;
            this.lastUsed = Instant.now();
        }
    }

    public Map<String, Object> open(long projectId, String pagePath) {
        cleanExpired();
        if (sessions.size() >= MAX_SESSIONS) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "MCP_BROWSER_BUSY",
                "浏览器会话已满（最多 " + MAX_SESSIONS + " 个），请先关闭旧会话");
        }
        ProjectResponse project = projects.get(projectId);
        if (!"ACTIVE".equals(project.status())) {
            throw new ApiException(HttpStatus.CONFLICT, "PROJECT_ARCHIVED", "已归档项目不能浏览");
        }
        String url = policy.validatePagePath(project.baseUrl(), pagePath);
        Playwright playwright = null;
        Browser browser = null;
        BrowserContext context = null;
        try {
            playwright = Playwright.create();
            browser = playwright.chromium().launch();
            context = browser.newContext(new Browser.NewContextOptions()
                .setServiceWorkers(ServiceWorkerPolicy.BLOCK).setAcceptDownloads(false)
                .setViewportSize(1280, 800));
            AtomicInteger blocked = new AtomicInteger();
            BrowserContext routed = context;
            routed.route("**/*", route -> {
                try {
                    policy.validateRequestUrl(route.request().url(), project.baseUrl());
                    route.resume();
                } catch (RuntimeException error) {
                    blocked.incrementAndGet();
                    route.abort();
                }
            });
            Page page = routed.newPage();
            navigate(page, url, project.baseUrl());
            List<DomElement> elements = extract(page);
            Session session = new Session(UUID.randomUUID().toString(),
                AuthContext.current().workspaceId(), projectId, project.baseUrl(),
                playwright, browser, routed, page, blocked, elements, pagePath);
            sessions.put(session.id, session);
            return view(session);
        } catch (PlaywrightException error) {
            closeQuietly(context, browser, playwright);
            throw new ApiException(HttpStatus.BAD_GATEWAY, "MCP_BROWSER_FAILED",
                "浏览器打开页面失败：" + error.getMessage());
        } catch (RuntimeException error) {
            closeQuietly(context, browser, playwright);
            throw error;
        }
    }

    public Map<String, Object> snapshot(String sessionId) {
        Session session = require(sessionId);
        refresh(session);
        return view(session);
    }

    public Map<String, Object> act(String sessionId, String action, String elementId, String value,
                                   String pagePath, Integer timeoutMs) {
        Session session = require(sessionId);
        if (action == null || action.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "action 不能为空");
        }
        try {
            switch (action) {
                case "click" -> locator(session, elementId).click();
                case "fill" -> {
                    requireValue(value, 500);
                    locator(session, elementId).fill(value);
                }
                case "selectOption" -> {
                    requireValue(value, 80);
                    locator(session, elementId).selectOption(value);
                }
                case "check" -> locator(session, elementId).check();
                case "uncheck" -> locator(session, elementId).uncheck();
                case "press" -> {
                    requireValue(value, 40);
                    if (elementId == null || elementId.isBlank()) session.page.keyboard().press(value);
                    else locator(session, elementId).press(value);
                }
                case "goto" -> {
                    if (pagePath == null || pagePath.isBlank()) {
                        throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "goto 需要 pagePath");
                    }
                    navigate(session.page, policy.validatePagePath(session.baseUrl, pagePath), session.baseUrl);
                }
                case "wait" -> session.page.waitForTimeout(clamp(timeoutMs == null ? 1000 : timeoutMs, 100, 10000));
                default -> throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR",
                    "不支持的动作：" + action);
            }
            if (!"wait".equals(action) && !"goto".equals(action)) {
                try {
                    session.page.waitForLoadState(LoadState.DOMCONTENTLOADED,
                        new Page.WaitForLoadStateOptions().setTimeout(5000));
                } catch (PlaywrightException ignored) { }
                session.page.waitForTimeout(200);
            }
            session.lastUsed = Instant.now();
            refresh(session);
            Map<String, Object> result = view(session);
            result.put("action", action);
            return result;
        } catch (PlaywrightException | IllegalStateException error) {
            throw new ApiException(HttpStatus.CONFLICT, "MCP_BROWSER_ACTION_FAILED",
                "浏览器操作失败：" + error.getMessage());
        }
    }

    public Map<String, Object> close(String sessionId) {
        Session session = sessions.remove(sessionId);
        if (session == null) return Map.of("closed", false, "sessionId", sessionId);
        closeQuietly(session.context, session.browser, session.playwright);
        return Map.of("closed", true, "sessionId", sessionId);
    }

    private Session require(String sessionId) {
        cleanExpired();
        Session session = sessionId == null ? null : sessions.get(sessionId);
        if (session == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "MCP_SESSION_NOT_FOUND",
                "浏览器会话不存在或已过期，请重新 browser_open");
        }
        if (session.workspaceId != AuthContext.current().workspaceId()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "MCP_SESSION_FORBIDDEN", "无权访问该浏览器会话");
        }
        session.lastUsed = Instant.now();
        return session;
    }

    private Map<String, Object> view(Session session) {
        String title = "";
        try { title = session.page.title(); } catch (RuntimeException ignored) { }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("sessionId", session.id);
        body.put("projectId", session.projectId);
        body.put("pageUrl", session.page.url());
        body.put("pagePath", session.pagePath);
        body.put("title", title);
        body.put("totalElements", session.elements.size());
        body.put("blockedRequests", session.blockedRequests.get());
        body.put("elements", session.elements);
        body.put("hint", "使用 elementId 调用 browser_act；跨页/多页上下文用 get_flow_context，"
            + "或用 get_skill 读取测试规则后生成用例。");
        return body;
    }

    private void refresh(Session session) {
        policy.validateRequestUrl(session.page.url(), session.baseUrl);
        session.elements = extract(session.page);
        session.pagePath = pathOf(session.page.url());
        session.lastUsed = Instant.now();
    }

    private List<DomElement> extract(Page page) {
        RawDomScan raw = json.convertValue(page.evaluate(DomExtractionScript.SCRIPT), RawDomScan.class);
        List<DomElement> elements = new ArrayList<>();
        for (DomElement element : raw.elements()) {
            List<LocatorCandidate> candidates = new ArrayList<>();
            for (LocatorCandidate candidate : element.locatorCandidates()) {
                candidates.add(candidate.withVerifiedUnique(isUnique(page, candidate)));
            }
            elements.add(element.withCandidates(candidates));
        }
        return elements;
    }

    private void navigate(Page page, String url, String baseUrl) {
        Response response = page.navigate(url, new Page.NavigateOptions()
            .setWaitUntil(WaitUntilState.DOMCONTENTLOADED).setTimeout(15_000));
        policy.validateRequestUrl(page.url(), baseUrl);
        if (response == null || !response.ok()) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "MCP_PAGE_FAILED",
                (response == null ? "没有收到页面响应" : "页面返回 HTTP " + response.status()));
        }
    }

    private Locator locator(Session session, String elementId) {
        if (elementId == null || elementId.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "该动作需要 elementId");
        }
        DomElement element = session.elements.stream()
            .filter(item -> item.elementId().equals(elementId))
            .findFirst().orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND,
                "MCP_ELEMENT_NOT_FOUND", "元素不在当前页面快照中：" + elementId));
        for (LocatorCandidate candidate : element.locatorCandidates()) {
            if (!Boolean.TRUE.equals(candidate.verifiedUnique())) continue;
            try {
                Locator locator = switch (candidate.strategy()) {
                    case "testId" -> session.page.getByTestId(candidate.value());
                    case "role" -> session.page.getByRole(
                        AriaRole.valueOf(candidate.value().toUpperCase(Locale.ROOT)),
                        new Page.GetByRoleOptions().setName(candidate.name()).setExact(true));
                    case "label" -> session.page.getByLabel(candidate.value(),
                        new Page.GetByLabelOptions().setExact(true));
                    case "placeholder" -> session.page.getByPlaceholder(candidate.value(),
                        new Page.GetByPlaceholderOptions().setExact(true));
                    case "id" -> session.page.locator("[id=\"" + cssString(candidate.value()) + "\"]");
                    case "name" -> session.page.locator("[name=\"" + cssString(candidate.value()) + "\"]");
                    case "css" -> session.page.locator(candidate.value());
                    default -> null;
                };
                if (locator != null && locator.count() == 1) return locator;
            } catch (RuntimeException ignored) { }
        }
        throw new ApiException(HttpStatus.CONFLICT, "MCP_ELEMENT_STALE",
            "元素定位失效，请重新 browser_snapshot：" + elementId);
    }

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
        } catch (PlaywrightException | IllegalArgumentException error) {
            return false;
        }
    }

    private void cleanExpired() {
        Instant deadline = Instant.now().minusSeconds(IDLE_SECONDS);
        for (Map.Entry<String, Session> entry : sessions.entrySet()) {
            Session session = entry.getValue();
            if (session.lastUsed.isBefore(deadline)) {
                sessions.remove(entry.getKey());
                closeQuietly(session.context, session.browser, session.playwright);
            }
        }
    }

    private static void closeQuietly(BrowserContext context, Browser browser, Playwright playwright) {
        try { if (context != null) context.close(); } catch (RuntimeException ignored) { }
        try { if (browser != null) browser.close(); } catch (RuntimeException ignored) { }
        try { if (playwright != null) playwright.close(); } catch (RuntimeException ignored) { }
    }

    private static String pathOf(String url) {
        try { return URI.create(url).getRawPath(); } catch (RuntimeException error) { return null; }
    }

    private static String cssString(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private static void requireValue(String value, int max) {
        if (value == null || value.isEmpty() || value.length() > max) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "value 不能为空且不能超过 " + max + " 字符");
        }
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private record RawDomScan(List<DomElement> elements, int totalElements, boolean truncated) {}

    @PreDestroy
    public void shutdown() {
        for (Session session : sessions.values()) {
            closeQuietly(session.context, session.browser, session.playwright);
        }
        sessions.clear();
    }
}
