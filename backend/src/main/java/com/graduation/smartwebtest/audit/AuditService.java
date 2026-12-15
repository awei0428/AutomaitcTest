package com.graduation.smartwebtest.audit;

import com.graduation.smartwebtest.api.ApiException;
import com.graduation.smartwebtest.auth.AuthContext;
import com.graduation.smartwebtest.project.PageResponse;
import jakarta.servlet.http.HttpServletRequest;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * 工作空间级操作日志。日志写入失败只记录服务端告警，不影响正在进行的业务操作。
 */
@Service
public class AuditService {
    private static final Logger log = LoggerFactory.getLogger(AuditService.class);
    private final JdbcTemplate jdbc;

    public AuditService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public void record(String action, String targetType, Object targetId, String summary) {
        AuthContext.Principal principal = AuthContext.currentOrNull();
        if (principal == null) return;
        record(principal, action, targetType, targetId, summary);
    }

    public void record(AuthContext.Principal principal, String action, String targetType,
                       Object targetId, String summary) {
        if (principal == null) return;
        try {
            RequestInfo request = requestInfo();
            jdbc.update("INSERT INTO audit_log(workspace_id,user_id,username,action,target_type," +
                    "target_id,summary,ip,user_agent,created_at) VALUES (?,?,?,?,?,?,?,?,?,UTC_TIMESTAMP(3))",
                principal.workspaceId(), principal.userId(), principal.username(),
                limit(action, 64), limit(targetType, 32),
                targetId == null ? null : limit(targetId.toString(), 64),
                limit(summary == null ? "" : summary, 500),
                request.ip(), request.userAgent());
        } catch (RuntimeException error) {
            log.warn("操作日志写入失败 action={} user={}", action, principal.username(), error);
        }
    }

    public PageResponse<AuditEntry> list(int page, int size, Long userId, String action, String keyword) {
        AuthContext.admin();
        if (page < 1 || page > 10000 || size < 1 || size > 100)
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "分页参数超出范围");
        if (action != null && !action.isBlank() && action.length() > 64)
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "操作类型不合法");
        String trimmedKeyword = keyword == null ? "" : keyword.trim();
        if (trimmedKeyword.length() > 100)
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "搜索内容过长");
        StringBuilder where = new StringBuilder(" WHERE workspace_id=?");
        List<Object> args = new ArrayList<>();
        args.add(AuthContext.current().workspaceId());
        if (userId != null) { where.append(" AND user_id=?"); args.add(userId); }
        if (action != null && !action.isBlank()) { where.append(" AND action=?"); args.add(action); }
        if (!trimmedKeyword.isEmpty()) {
            where.append(" AND (username LIKE ? OR summary LIKE ? OR target_id LIKE ?)");
            String like = "%" + trimmedKeyword + "%";
            args.add(like); args.add(like); args.add(like);
        }
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM audit_log" + where,
            Long.class, args.toArray());
        List<Object> pageArgs = new ArrayList<>(args);
        pageArgs.add(size);
        pageArgs.add((page - 1) * size);
        List<AuditEntry> items = jdbc.query("SELECT * FROM audit_log" + where +
                " ORDER BY created_at DESC, id DESC LIMIT ? OFFSET ?",
            (rs, row) -> new AuditEntry(
                Long.toString(rs.getLong("id")),
                rs.getObject("user_id") == null ? null : Long.toString(rs.getLong("user_id")),
                rs.getString("username"), rs.getString("action"),
                rs.getString("target_type"), rs.getString("target_id"),
                rs.getString("summary"), rs.getString("ip"), rs.getString("user_agent"),
                rs.getObject("created_at", LocalDateTime.class).toInstant(ZoneOffset.UTC)),
            pageArgs.toArray());
        return new PageResponse<>(items, page, size, total == null ? 0 : total);
    }

    public List<String> actions() {
        AuthContext.admin();
        return jdbc.queryForList("SELECT DISTINCT action FROM audit_log WHERE workspace_id=? " +
            "ORDER BY action", String.class, AuthContext.current().workspaceId());
    }

    private static RequestInfo requestInfo() {
        try {
            var attributes = RequestContextHolder.getRequestAttributes();
            if (!(attributes instanceof ServletRequestAttributes servlet)) return new RequestInfo(null, null);
            HttpServletRequest request = servlet.getRequest();
            String forwarded = request.getHeader("X-Forwarded-For");
            String ip = forwarded == null || forwarded.isBlank()
                ? request.getRemoteAddr() : forwarded.split(",")[0].trim();
            String userAgent = request.getHeader("User-Agent");
            return new RequestInfo(limit(ip, 64), limit(userAgent, 300));
        } catch (RuntimeException error) {
            return new RequestInfo(null, null);
        }
    }

    private static String limit(String value, int max) {
        if (value == null) return null;
        return value.length() <= max ? value : value.substring(0, max);
    }

    private record RequestInfo(String ip, String userAgent) {}
}
