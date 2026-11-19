package com.graduation.smartwebtest.dom;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.graduation.smartwebtest.api.ApiException;
import com.graduation.smartwebtest.project.ProjectRepository;
import com.graduation.smartwebtest.project.ProjectResponse;
import com.graduation.smartwebtest.project.ProjectService;
import com.graduation.smartwebtest.security.TargetUrlPolicy;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.PlaywrightException;
import com.microsoft.playwright.options.AriaRole;
import com.microsoft.playwright.options.ServiceWorkerPolicy;
import com.microsoft.playwright.options.WaitUntilState;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
public class DomScanService {
    private static final Semaphore SCAN_SLOTS = new Semaphore(2);

    private final ProjectService projectService;
    private final ProjectRepository repository;
    private final TargetUrlPolicy targetUrlPolicy;
    private final ObjectMapper json;

    public DomScanService(ProjectService projectService, ProjectRepository repository,
                          TargetUrlPolicy targetUrlPolicy, ObjectMapper json) {
        this.projectService = projectService;
        this.repository = repository;
        this.targetUrlPolicy = targetUrlPolicy;
        this.json = json;
    }

    public DomScanResponse scan(long projectId, String pagePath) {
        ProjectResponse project = projectService.get(projectId);
        if (!project.status().equals("ACTIVE")) {
            throw new ApiException(HttpStatus.CONFLICT, "PROJECT_ARCHIVED", "已归档项目不能扫描");
        }
        String pageUrl = targetUrlPolicy.validatePagePath(project.baseUrl(), pagePath);
        if (!SCAN_SLOTS.tryAcquire()) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "SCAN_BUSY", "浏览器扫描任务已满");
        }
        try {
            return scanInOwnBrowser(project, pagePath, pageUrl);
        } catch (PlaywrightException exception) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "BROWSER_SCAN_FAILED", "浏览器扫描失败");
        } finally {
            SCAN_SLOTS.release();
        }
    }

    public DomScanResponse getSnapshot(long projectId) {
        return readSnapshot(projectId, repository.findDomSnapshot(projectId));
    }

    public DomScanResponse getSnapshot(long projectId, String pagePath) {
        return readSnapshot(projectId, repository.findDomSnapshot(projectId, pagePath));
    }

    public List<ProjectRepository.SnapshotSummary> listSnapshots(long projectId) {
        projectService.get(projectId);
        return repository.snapshots(projectId);
    }

    private DomScanResponse readSnapshot(long projectId, java.util.Optional<String> stored) {
        projectService.get(projectId);
        String snapshot = stored.orElseThrow(() -> new ApiException(
            HttpStatus.NOT_FOUND, "DOM_SNAPSHOT_NOT_FOUND", "项目尚无 DOM 快照"));
        try {
            return json.readValue(snapshot, DomScanResponse.class);
        } catch (JsonProcessingException exception) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "SNAPSHOT_INVALID", "DOM 快照读取失败");
        }
    }

    public byte[] captureForAi(long projectId, String pagePath) {
        ProjectResponse project = projectService.get(projectId);
        String url = targetUrlPolicy.validatePagePath(project.baseUrl(), pagePath);
        if (!SCAN_SLOTS.tryAcquire()) throw new ApiException(HttpStatus.TOO_MANY_REQUESTS,
            "SCAN_BUSY", "浏览器扫描任务已满");
        try (Playwright playwright = Playwright.create()) {
            Browser browser = playwright.chromium().launch();
            try {
                BrowserContext context = browser.newContext(new Browser.NewContextOptions()
                    .setViewportSize(1280, 720).setServiceWorkers(ServiceWorkerPolicy.BLOCK)
                    .setAcceptDownloads(false));
                try {
                    context.route("**/*", route -> {
                        try {
                            targetUrlPolicy.validateRequestUrl(route.request().url(), project.baseUrl());
                            route.resume();
                        } catch (RuntimeException error) { route.abort(); }
                    });
                    Page page = context.newPage();
                    page.navigate(url, new Page.NavigateOptions()
                        .setWaitUntil(WaitUntilState.DOMCONTENTLOADED).setTimeout(15_000));
                    byte[] image = page.screenshot(new Page.ScreenshotOptions().setFullPage(false));
                    if (image.length > 1_500_000) throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY,
                        "AI_SCREENSHOT_TOO_LARGE", "页面截图过大，请关闭视觉分析");
                    return image;
                } finally { context.close(); }
            } finally { browser.close(); }
        } catch (PlaywrightException error) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "AI_SCREENSHOT_FAILED", "页面截图获取失败");
        } finally { SCAN_SLOTS.release(); }
    }

    private DomScanResponse scanInOwnBrowser(ProjectResponse project, String pagePath, String pageUrl) {
        try (Playwright playwright = Playwright.create()) {
            Browser browser = playwright.chromium().launch();
            try {
                BrowserContext context = browser.newContext(new Browser.NewContextOptions()
                    .setServiceWorkers(ServiceWorkerPolicy.BLOCK)
                    .setAcceptDownloads(false));
                try {
                    AtomicInteger blockedRequests = new AtomicInteger();
                    context.route("**/*", route -> {
                        try {
                            targetUrlPolicy.validateRequestUrl(route.request().url(), project.baseUrl());
                            route.resume();
                        } catch (ApiException exception) {
                            blockedRequests.incrementAndGet();
                            route.abort();
                        }
                    });
                    Page page = context.newPage();
                    page.navigate(pageUrl, new Page.NavigateOptions()
                        .setWaitUntil(WaitUntilState.DOMCONTENTLOADED)
                        .setTimeout(15_000));
                    targetUrlPolicy.validateRequestUrl(page.url(), project.baseUrl());
                    RawDomScan raw = json.convertValue(page.evaluate(DomExtractionScript.SCRIPT), RawDomScan.class);
                    List<DomElement> elements = raw.elements().stream()
                        .map(element -> verifyCandidates(page, element))
                        .toList();
                    DomScanResponse response = new DomScanResponse(page.url(), pagePath, Instant.now(),
                        elements, raw.truncated(), raw.totalElements(), blockedRequests.get());
                    saveSnapshot(project.id(), pagePath, response);
                    return response;
                } finally {
                    context.close();
                }
            } finally {
                browser.close();
            }
        }
    }

    private DomElement verifyCandidates(Page page, DomElement element) {
        List<LocatorCandidate> candidates = element.locatorCandidates().stream()
            .map(candidate -> candidate.withVerifiedUnique(isUnique(page, candidate)))
            .toList();
        return element.withCandidates(candidates);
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
        } catch (PlaywrightException | IllegalArgumentException exception) {
            return false;
        }
    }

    private static String cssString(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private void saveSnapshot(String projectId, String pagePath, DomScanResponse response) {
        try {
            if (repository.saveDomSnapshot(Long.parseLong(projectId), pagePath,
                json.writeValueAsString(response), response.totalElements(), response.truncated()) == 0) {
                throw new ApiException(HttpStatus.CONFLICT, "PROJECT_ARCHIVED", "项目状态已变化");
            }
        } catch (JsonProcessingException exception) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "SNAPSHOT_INVALID", "DOM 快照保存失败");
        }
    }

    private record RawDomScan(List<DomElement> elements, int totalElements, boolean truncated) {}
}
