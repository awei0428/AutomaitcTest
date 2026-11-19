package com.graduation.smartwebtest.project;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class ProjectRepository {
    private static final RowMapper<ProjectResponse> MAPPER = (rs, rowNum) ->
        new ProjectResponse(
            Long.toString(rs.getLong("id")),
            rs.getString("name"),
            rs.getString("description"),
            rs.getString("base_url"),
            rs.getString("status"),
            rs.getString("dom_page_path"),
            toInstant(rs.getObject("dom_scanned_at", LocalDateTime.class)),
            toInstant(rs.getObject("created_at", LocalDateTime.class)),
            toInstant(rs.getObject("updated_at", LocalDateTime.class))
        );

    private final JdbcTemplate jdbc;

    public ProjectRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public long create(String name, String description, String baseUrl, long workspaceId) {
        GeneratedKeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO test_project(name, description, base_url, workspace_id, status, created_at, updated_at) " +
                "VALUES (?, ?, ?, ?, 'ACTIVE', UTC_TIMESTAMP(3), UTC_TIMESTAMP(3))",
                Statement.RETURN_GENERATED_KEYS
            );
            statement.setString(1, name);
            statement.setString(2, description);
            statement.setString(3, baseUrl);
            statement.setLong(4, workspaceId);
            return statement;
        }, keys);
        return keys.getKey().longValue();
    }

    public Optional<ProjectResponse> findById(long id, long workspaceId) {
        return jdbc.query(
            "SELECT id, name, description, base_url, status, dom_page_path, dom_scanned_at, " +
            "created_at, updated_at FROM test_project WHERE id = ? AND workspace_id = ?",
            MAPPER, id, workspaceId
        ).stream().findFirst();
    }

    public List<ProjectResponse> list(long workspaceId, String status, int limit, int offset) {
        String sql = "SELECT id, name, description, base_url, status, dom_page_path, dom_scanned_at, " +
            "created_at, updated_at FROM test_project";
        if (status == null) {
            return jdbc.query(sql + " WHERE workspace_id=? ORDER BY updated_at DESC, id DESC LIMIT ? OFFSET ?",
                MAPPER, workspaceId, limit, offset);
        }
        return jdbc.query(sql + " WHERE workspace_id=? AND status = ? ORDER BY updated_at DESC, id DESC LIMIT ? OFFSET ?",
            MAPPER, workspaceId, status, limit, offset);
    }

    public long count(long workspaceId, String status) {
        Long value = status == null
            ? jdbc.queryForObject("SELECT COUNT(*) FROM test_project WHERE workspace_id=?", Long.class, workspaceId)
            : jdbc.queryForObject("SELECT COUNT(*) FROM test_project WHERE workspace_id=? AND status = ?",
                Long.class, workspaceId, status);
        return value == null ? 0 : value;
    }

    public int update(long id, String name, String description, String baseUrl, boolean baseUrlChanged) {
        if (baseUrlChanged) {
            jdbc.update("DELETE FROM page_snapshot WHERE project_id=?", id);
            return jdbc.update("UPDATE test_project SET name = ?, description = ?, base_url = ?, " +
                "dom_page_path = NULL, dom_snapshot = NULL, dom_scanned_at = NULL, " +
                "updated_at = UTC_TIMESTAMP(3) WHERE id = ? AND status = 'ACTIVE'",
                name, description, baseUrl, id);
        }
        return jdbc.update("UPDATE test_project SET name = ?, description = ?, updated_at = UTC_TIMESTAMP(3) " +
            "WHERE id = ? AND status = 'ACTIVE'", name, description, id);
    }

    public void archive(long id) {
        jdbc.update("UPDATE test_project SET status = 'ARCHIVED', updated_at = UTC_TIMESTAMP(3) " +
            "WHERE id = ? AND status = 'ACTIVE'", id);
    }

    @Transactional
    public int saveDomSnapshot(long id, String pagePath, String snapshotJson,
                               int totalElements, boolean truncated) {
        int updated = jdbc.update("UPDATE test_project SET dom_page_path = ?, dom_snapshot = ?, " +
            "dom_scanned_at = UTC_TIMESTAMP(3), updated_at = UTC_TIMESTAMP(3) " +
            "WHERE id = ? AND status = 'ACTIVE'", pagePath, snapshotJson, id);
        if (updated != 0) jdbc.update("INSERT INTO page_snapshot(project_id,page_path,snapshot,total_elements,truncated,scanned_at) " +
            "VALUES (?,?,?,?,?,UTC_TIMESTAMP(3)) ON DUPLICATE KEY UPDATE snapshot=VALUES(snapshot), " +
            "total_elements=VALUES(total_elements),truncated=VALUES(truncated),scanned_at=VALUES(scanned_at)",
            id, pagePath, snapshotJson, totalElements, truncated);
        return updated;
    }

    public Optional<String> findDomSnapshot(long id) {
        return jdbc.query("SELECT snapshot FROM page_snapshot WHERE project_id=? " +
            "ORDER BY scanned_at DESC, page_path LIMIT 1", rs -> {
            if (!rs.next()) return Optional.empty();
            return Optional.ofNullable(rs.getString(1));
        }, id);
    }

    public Optional<String> findDomSnapshot(long id, String pagePath) {
        return jdbc.query("SELECT snapshot FROM page_snapshot WHERE project_id=? AND page_path=?", rs -> {
            if (!rs.next()) return Optional.empty();
            return Optional.ofNullable(rs.getString(1));
        }, id, pagePath);
    }

    public record SnapshotSummary(String pagePath, java.time.Instant scannedAt,
                                  int totalElements, boolean truncated) {}

    public List<SnapshotSummary> snapshots(long projectId) {
        return jdbc.query("SELECT page_path,scanned_at,total_elements,truncated FROM page_snapshot " +
            "WHERE project_id=? ORDER BY scanned_at DESC,page_path",
            (rs, n) -> new SnapshotSummary(rs.getString(1),
                toInstant(rs.getObject(2, LocalDateTime.class)), rs.getInt(3), rs.getBoolean(4)), projectId);
    }

    private static java.time.Instant toInstant(LocalDateTime value) {
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }
}
