package com.graduation.smartwebtest.project;

import com.graduation.smartwebtest.api.ApiException;
import com.graduation.smartwebtest.auth.AuthContext;
import com.graduation.smartwebtest.security.TargetUrlPolicy;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ProjectService {
    private final ProjectRepository repository;
    private final TargetUrlPolicy targetUrlPolicy;

    public ProjectService(ProjectRepository repository, TargetUrlPolicy targetUrlPolicy) {
        this.repository = repository;
        this.targetUrlPolicy = targetUrlPolicy;
    }

    @Transactional
    public ProjectResponse create(ProjectRequest request) {
        String name = normalizeName(request.name());
        String baseUrl = targetUrlPolicy.validateBaseUrl(request.baseUrl());
        long id = repository.create(name, normalizeDescription(request.description()), baseUrl,
            AuthContext.current().workspaceId());
        return get(id);
    }

    public ProjectResponse get(long id) {
        return repository.findById(id, AuthContext.current().workspaceId()).orElseThrow(() -> new ApiException(
            HttpStatus.NOT_FOUND, "PROJECT_NOT_FOUND", "测试项目不存在"));
    }

    public PageResponse<ProjectResponse> list(int page, int size, String status) {
        if (page < 1 || page > 10000 || size < 1 || size > 100) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "分页参数超出范围");
        }
        if (status != null && !status.equals("ACTIVE") && !status.equals("ARCHIVED")) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "项目状态不合法");
        }
        int offset = (page - 1) * size;
        long workspaceId = AuthContext.current().workspaceId();
        return new PageResponse<>(repository.list(workspaceId, status, size, offset), page, size,
            repository.count(workspaceId, status));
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
        return get(id);
    }

    @Transactional
    public ProjectResponse archive(long id) {
        get(id);
        repository.archive(id);
        return get(id);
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
