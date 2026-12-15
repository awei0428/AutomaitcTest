package com.graduation.smartwebtest.casework;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.graduation.smartwebtest.dom.DomScanResponse;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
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
                    coverage(rs),
                    testData(rs),
                    dataSets(rs),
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
                       DomScanResponse snapshot, List<TestStep> steps, CaseCoverage coverage,
                       List<CaseTestData> testData, List<CaseDataSet> dataSets, String source) {
        String elementMap = serialize(snapshot);
        String stepJson = serialize(steps);
        String tagsJson = coverage == null || coverage.tags() == null || coverage.tags().isEmpty()
            ? null : serialize(coverage.tags());
        String testDataJson = testData == null || testData.isEmpty() ? null : serialize(testData);
        String dataSetsJson = dataSets == null || dataSets.isEmpty() ? null : serialize(dataSets);
        GeneratedKeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO test_case(project_id, title, requirement_text, page_path, element_map, steps, " +
                "source, case_type, technique, priority, coverage_tags, test_data, data_sets, status, version, " +
                "created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'DRAFT', 1, " +
                "UTC_TIMESTAMP(3), UTC_TIMESTAMP(3))",
                Statement.RETURN_GENERATED_KEYS
            );
            statement.setLong(1, projectId);
            statement.setString(2, title);
            statement.setString(3, requirement);
            statement.setString(4, pagePath);
            statement.setString(5, elementMap);
            statement.setString(6, stepJson);
            statement.setString(7, source);
            statement.setString(8, coverage == null ? null : coverage.caseType());
            statement.setString(9, coverage == null ? null : coverage.technique());
            statement.setString(10, coverage == null ? null : coverage.priority());
            statement.setString(11, tagsJson);
            statement.setString(12, testDataJson);
            statement.setString(13, dataSetsJson);
            return statement;
        }, keys);
        return keys.getKey().longValue();
    }

    public Optional<CaseResponse> findById(long id) {
        return jdbc.query("SELECT * FROM test_case WHERE id = ? AND deleted_at IS NULL",
            detailMapper, id).stream().findFirst();
    }

    public List<CaseSummary> list(long projectId, String status, int limit, int offset) {
        RowMapper<CaseSummary> mapper = (rs, rowNum) -> new CaseSummary(
            Long.toString(rs.getLong("id")), Long.toString(rs.getLong("project_id")),
            rs.getString("title"), rs.getString("page_path"), coverage(rs), rs.getString("source"),
            rs.getString("status"), rs.getInt("version"),
            rs.getObject("updated_at", LocalDateTime.class).toInstant(ZoneOffset.UTC));
        String sql = "SELECT id, project_id, title, page_path, source, status, version, updated_at, " +
            "case_type, technique, priority, coverage_tags " +
            "FROM test_case WHERE project_id = ? AND deleted_at IS NULL";
        if (status == null) {
            return jdbc.query(sql + " ORDER BY updated_at DESC, id DESC LIMIT ? OFFSET ?",
                mapper, projectId, limit, offset);
        }
        return jdbc.query(sql + " AND status = ? ORDER BY updated_at DESC, id DESC LIMIT ? OFFSET ?",
            mapper, projectId, status, limit, offset);
    }

    public long count(long projectId, String status) {
        Long value = status == null
            ? jdbc.queryForObject("SELECT COUNT(*) FROM test_case WHERE project_id = ? AND deleted_at IS NULL",
                Long.class, projectId)
            : jdbc.queryForObject("SELECT COUNT(*) FROM test_case WHERE project_id = ? " +
                "AND status = ? AND deleted_at IS NULL", Long.class, projectId, status);
        return value == null ? 0 : value;
    }

    public long activeRuns(long caseId) {
        Long value = jdbc.queryForObject("SELECT COUNT(*) FROM test_run WHERE case_id = ? " +
            "AND status IN ('QUEUED','RUNNING')", Long.class, caseId);
        return value == null ? 0 : value;
    }

    public int softDelete(long caseId) {
        return jdbc.update("UPDATE test_case SET deleted_at = UTC_TIMESTAMP(3), status = 'ARCHIVED', " +
            "version = version + 1, updated_at = UTC_TIMESTAMP(3) " +
            "WHERE id = ? AND deleted_at IS NULL", caseId);
    }

    public int softDelete(long projectId, List<Long> caseIds) {
        if (caseIds.isEmpty()) return 0;
        String placeholders = String.join(",", java.util.Collections.nCopies(caseIds.size(), "?"));
        java.util.List<Object> args = new java.util.ArrayList<>();
        args.add(projectId);
        args.addAll(caseIds);
        return jdbc.update("UPDATE test_case SET deleted_at = UTC_TIMESTAMP(3), status = 'ARCHIVED', " +
            "version = version + 1, updated_at = UTC_TIMESTAMP(3) " +
            "WHERE project_id = ? AND deleted_at IS NULL AND id IN (" + placeholders + ") " +
            "AND id NOT IN (SELECT DISTINCT case_id FROM test_run WHERE status IN ('QUEUED','RUNNING'))",
            args.toArray());
    }

    public List<Long> findIds(long projectId, List<Long> caseIds) {
        if (caseIds.isEmpty()) return List.of();
        String placeholders = String.join(",", java.util.Collections.nCopies(caseIds.size(), "?"));
        java.util.List<Object> args = new java.util.ArrayList<>();
        args.add(projectId);
        args.addAll(caseIds);
        return jdbc.queryForList("SELECT id FROM test_case WHERE project_id = ? " +
            "AND deleted_at IS NULL AND id IN (" + placeholders + ")", Long.class, args.toArray());
    }

    public int update(long id, int version, String title, String requirement, List<TestStep> steps,
                      List<CaseTestData> testData, List<CaseDataSet> dataSets) {
        String testDataJson = testData == null ? null
            : (testData.isEmpty() ? "[]" : serialize(testData));
        String dataSetsJson = dataSets == null ? null
            : (dataSets.isEmpty() ? "[]" : serialize(dataSets));
        return jdbc.update("UPDATE test_case SET title = ?, requirement_text = ?, steps = ?, " +
            "test_data = COALESCE(?, test_data), data_sets = COALESCE(?, data_sets), " +
            "status = 'DRAFT', version = version + 1, updated_at = UTC_TIMESTAMP(3) " +
            "WHERE id = ? AND version = ? AND status <> 'ARCHIVED'",
            title, requirement, serialize(steps), testDataJson, dataSetsJson, id, version);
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

    private CaseCoverage coverage(ResultSet rs) throws SQLException {
        String type = rs.getString("case_type");
        String technique = rs.getString("technique");
        String priority = rs.getString("priority");
        String tagsJson = rs.getString("coverage_tags");
        List<String> tags = List.of();
        if (tagsJson != null && !tagsJson.isBlank()) {
            try {
                tags = json.readValue(tagsJson, new TypeReference<List<String>>() {});
            } catch (JsonProcessingException exception) {
                throw new IllegalStateException("Stored coverage tags are invalid", exception);
            }
        }
        if (type == null && technique == null && priority == null && tags.isEmpty()) return null;
        return new CaseCoverage(type, technique, priority, tags);
    }

    private List<CaseTestData> testData(ResultSet rs) throws SQLException {
        String testDataJson = rs.getString("test_data");
        if (testDataJson == null || testDataJson.isBlank()) return List.of();
        try {
            return json.readValue(testDataJson, new TypeReference<List<CaseTestData>>() {});
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Stored case test data is invalid", exception);
        }
    }

    private List<CaseDataSet> dataSets(ResultSet rs) throws SQLException {
        String jsonText = rs.getString("data_sets");
        if (jsonText == null || jsonText.isBlank()) return List.of();
        try {
            return json.readValue(jsonText, new TypeReference<List<CaseDataSet>>() {});
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Stored case data sets are invalid", exception);
        }
    }

    private String serialize(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("Case JSON serialization failed", exception);
        }
    }
}
