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

    public long create(String name, String description, String baseUrl) {
        GeneratedKeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO test_project(name, description, base_url, status, created_at, updated_at) " +
                "VALUES (?, ?, ?, 'ACTIVE', UTC_TIMESTAMP(3), UTC_TIMESTAMP(3))",
                Statement.RETURN_GENERATED_KEYS
            );
            statement.setString(1, name);
            statement.setString(2, description);
            statement.setString(3, baseUrl);
            return statement;
        }, keys);
        return keys.getKey().longValue();
    }

    public Optional<ProjectResponse> findById(long id) {
        return jdbc.query(
            "SELECT id, name, description, base_url, status, dom_page_path, dom_scanned_at, " +
            "created_at, updated_at FROM test_project WHERE id = ?",
            MAPPER, id
        ).stream().findFirst();
    }

    public List<ProjectResponse> list(String status, int limit, int offset) {
        String sql = "SELECT id, name, description, base_url, status, dom_page_path, dom_scanned_at, " +
            "created_at, updated_at FROM test_project";
        if (status == null) {
            return jdbc.query(sql + " ORDER BY updated_at DESC, id DESC LIMIT ? OFFSET ?", MAPPER, limit, offset);
        }
        return jdbc.query(sql + " WHERE status = ? ORDER BY updated_at DESC, id DESC LIMIT ? OFFSET ?",
            MAPPER, status, limit, offset);
    }

    public long count(String status) {
        Long value = status == null
            ? jdbc.queryForObject("SELECT COUNT(*) FROM test_project", Long.class)
            : jdbc.queryForObject("SELECT COUNT(*) FROM test_project WHERE status = ?", Long.class, status);
        return value == null ? 0 : value;
    }

    public int update(long id, String name, String description, String baseUrl, boolean baseUrlChanged) {
        if (baseUrlChanged) {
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

    public int saveDomSnapshot(long id, String pagePath, String snapshotJson) {
        return jdbc.update("UPDATE test_project SET dom_page_path = ?, dom_snapshot = ?, " +
            "dom_scanned_at = UTC_TIMESTAMP(3), updated_at = UTC_TIMESTAMP(3) " +
            "WHERE id = ? AND status = 'ACTIVE'", pagePath, snapshotJson, id);
    }

    public Optional<String> findDomSnapshot(long id) {
        return jdbc.query("SELECT dom_snapshot FROM test_project WHERE id = ?", rs -> {
            if (!rs.next()) return Optional.empty();
            return Optional.ofNullable(rs.getString(1));
        }, id);
    }

    private static java.time.Instant toInstant(LocalDateTime value) {
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }
}
