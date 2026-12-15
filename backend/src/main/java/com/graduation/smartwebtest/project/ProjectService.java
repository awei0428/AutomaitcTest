package com.graduation.smartwebtest.project;

import com.graduation.smartwebtest.api.ApiException;
import com.graduation.smartwebtest.audit.AuditService;
import com.graduation.smartwebtest.auth.AuthContext;
import com.graduation.smartwebtest.security.TargetUrlPolicy;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ProjectService {
    private final ProjectRepository repository;
    private final TargetUrlPolicy targetUrlPolicy;
    private final AuditService audit;

    public ProjectService(ProjectRepository repository, TargetUrlPolicy targetUrlPolicy, AuditService audit) {
        this.repository = repository;
        this.targetUrlPolicy = targetUrlPolicy;
        this.audit = audit;
    }

    @Transactional
    public ProjectResponse create(ProjectRequest request) {
        String name = normalizeName(request.name());
        String baseUrl = targetUrlPolicy.validateBaseUrl(request.baseUrl());
        long id = repository.create(name, normalizeDescription(request.description()), baseUrl,
            AuthContext.current().workspaceId());
        audit.record("PROJECT_CREATE", "PROJECT", id, "创建测试项目：" + name + "（" + baseUrl + "）");
        return get(id);
    }

    public ProjectResponse get(long id) {
        return repository.findById(id, AuthContext.current().workspaceId()).orElseThrow(() -> new ApiException(
            HttpStatus.NOT_FOUND, "PROJECT_NOT_FOUND", "测试项目不存在"));
    }

    public PageResponse<ProjectResponse> list(int page, int size, String status, boolean includeHidden) {
        if (page < 1 || page > 10000 || size < 1 || size > 100) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "分页参数超出范围");
        }
        if (status != null && !status.equals("ACTIVE") && !status.equals("ARCHIVED")) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "项目状态不合法");
        }
        int offset = (page - 1) * size;
        long workspaceId = AuthContext.current().workspaceId();
        return new PageResponse<>(repository.list(workspaceId, status, includeHidden, size, offset), page, size,
            repository.count(workspaceId, status, includeHidden));
    }

    /** MCP/Agent 可见项目：当前工作空间内 ACTIVE 且未隐藏、未删除。 */
    public List<ProjectResponse> listActiveVisible() {
        return repository.list(AuthContext.current().workspaceId(), "ACTIVE", false, 100, 0);
    }

    @Transactional
    public ProjectResponse update(long id, ProjectRequest request) {
        ProjectResponse current = get(id);
        if (current.status().equals("ARCHIVED")) {
            throw new ApiException(HttpStatus.CONFLICT, "PROJECT_ARCHIVED", "已归档项目不能修改");
        }
        String name = normalizeName(request.name());
        String baseUrl = targetUrlPolicy.validateBaseUrl(request.baseUrl());
        boolean changed = !baseUrl.equals(current.baseUrl());
        int updated = repository.update(id, name, normalizeDescription(request.description()), baseUrl, changed);
        if (updated == 0) {
            throw new ApiException(HttpStatus.CONFLICT, "PROJECT_ARCHIVED", "项目状态已变化");
        }
        audit.record("PROJECT_UPDATE", "PROJECT", id, "更新测试项目：" + name);
        return get(id);
    }

    @Transactional
    public ProjectResponse archive(long id) {
        ProjectResponse current = get(id);
        repository.archive(id);
        audit.record("PROJECT_ARCHIVE", "PROJECT", id, "归档测试项目：" + current.name());
        return get(id);
    }

    @Transactional
    public ProjectResponse restore(long id) {
        ProjectResponse current = get(id);
        repository.restore(id, AuthContext.current().workspaceId());
        audit.record("PROJECT_RESTORE", "PROJECT", id, "恢复测试项目：" + current.name());
        return get(id);
    }

    @Transactional
    public ProjectResponse setHidden(long id, boolean hidden) {
        ProjectResponse current = get(id);
        repository.setHidden(id, AuthContext.current().workspaceId(), hidden);
        audit.record(hidden ? "PROJECT_HIDE" : "PROJECT_UNHIDE", "PROJECT", id,
            (hidden ? "隐藏" : "取消隐藏") + "测试项目：" + current.name());
        return get(id);
    }

    @Transactional
    public void delete(long id) {
        ProjectResponse current = get(id);
        repository.softDelete(id, AuthContext.current().workspaceId());
        audit.record("PROJECT_DELETE", "PROJECT", id, "删除测试项目（软删除）：" + current.name());
    }

    private static String normalizeName(String value) {
        String name = value.trim();
        if (name.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "项目名称不能为空");
        }
        return name;
    }

    private static String normalizeDescription(String value) {
        if (value == null) return null;
        String description = value.trim();
        return description.isEmpty() ? null : description;
    }
}
