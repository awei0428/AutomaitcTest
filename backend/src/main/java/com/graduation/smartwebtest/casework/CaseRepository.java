package com.graduation.smartwebtest.casework;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.graduation.smartwebtest.dom.DomScanResponse;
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
public class CaseRepository {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final RowMapper<CaseResponse> detailMapper;

    public CaseRepository(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
        this.detailMapper = (rs, rowNum) -> {
            try {
                return new CaseResponse(
                    Long.toString(rs.getLong("id")),
                    Long.toString(rs.getLong("project_id")),
                    rs.getString("title"),
                    rs.getString("requirement_text"),
                    rs.getString("page_path"),
                    json.readValue(rs.getString("element_map"), DomScanResponse.class),
                    json.readValue(rs.getString("steps"), new TypeReference<List<TestStep>>() {}),
                    rs.getString("source"),
                    rs.getString("status"),
                    rs.getInt("version"),
                    rs.getObject("created_at", LocalDateTime.class).toInstant(ZoneOffset.UTC),
                    rs.getObject("updated_at", LocalDateTime.class).toInstant(ZoneOffset.UTC)
                );
            } catch (JsonProcessingException exception) {
                throw new IllegalStateException("Stored case JSON is invalid", exception);
            }
        };
    }

    public long create(long projectId, String title, String requirement, String pagePath,
                       DomScanResponse snapshot, List<TestStep> steps, String source) {
        String elementMap = serialize(snapshot);
        String stepJson = serialize(steps);
        GeneratedKeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO test_case(project_id, title, requirement_text, page_path, element_map, steps, " +
                "source, status, version, created_at, updated_at) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, 'DRAFT', 1, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3))",
                Statement.RETURN_GENERATED_KEYS
            );
            statement.setLong(1, projectId);
            statement.setString(2, title);
            statement.setString(3, requirement);
            statement.setString(4, pagePath);
            statement.setString(5, elementMap);
            statement.setString(6, stepJson);
            statement.setString(7, source);
            return statement;
        }, keys);
        return keys.getKey().longValue();
    }

    public Optional<CaseResponse> findById(long id) {
        return jdbc.query("SELECT * FROM test_case WHERE id = ?", detailMapper, id).stream().findFirst();
    }

    public List<CaseSummary> list(long projectId, String status, int limit, int offset) {
        RowMapper<CaseSummary> mapper = (rs, rowNum) -> new CaseSummary(
            Long.toString(rs.getLong("id")), Long.toString(rs.getLong("project_id")),
            rs.getString("title"), rs.getString("page_path"), rs.getString("source"),
            rs.getString("status"), rs.getInt("version"),
            rs.getObject("updated_at", LocalDateTime.class).toInstant(ZoneOffset.UTC));
        String sql = "SELECT id, project_id, title, page_path, source, status, version, updated_at " +
            "FROM test_case WHERE project_id = ?";
        if (status == null) {
            return jdbc.query(sql + " ORDER BY updated_at DESC, id DESC LIMIT ? OFFSET ?",
                mapper, projectId, limit, offset);
        }
        return jdbc.query(sql + " AND status = ? ORDER BY updated_at DESC, id DESC LIMIT ? OFFSET ?",
            mapper, projectId, status, limit, offset);
    }

    public long count(long projectId, String status) {
        Long value = status == null
            ? jdbc.queryForObject("SELECT COUNT(*) FROM test_case WHERE project_id = ?", Long.class, projectId)
            : jdbc.queryForObject("SELECT COUNT(*) FROM test_case WHERE project_id = ? AND status = ?",
                Long.class, projectId, status);
        return value == null ? 0 : value;
    }

    public int update(long id, int version, String title, String requirement, List<TestStep> steps) {
        return jdbc.update("UPDATE test_case SET title = ?, requirement_text = ?, steps = ?, " +
            "status = 'DRAFT', version = version + 1, updated_at = UTC_TIMESTAMP(3) " +
            "WHERE id = ? AND version = ? AND status <> 'ARCHIVED'",
            title, requirement, serialize(steps), id, version);
    }

    public int approve(long id, int version) {
        return jdbc.update("UPDATE test_case SET status = 'READY', version = version + 1, " +
            "updated_at = UTC_TIMESTAMP(3) WHERE id = ? AND version = ? AND status = 'DRAFT'",
            id, version);
    }

    public void archive(long id) {
        jdbc.update("UPDATE test_case SET status = 'ARCHIVED', version = version + 1, " +
            "updated_at = UTC_TIMESTAMP(3) WHERE id = ? AND status <> 'ARCHIVED'", id);
    }

    private String serialize(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("Case JSON serialization failed", exception);
        }
    }
}
