package com.graduation.smartwebtest.scenario;

import com.graduation.smartwebtest.api.ApiException;
import com.graduation.smartwebtest.audit.AuditService;
import com.graduation.smartwebtest.casework.CaseResponse;
import com.graduation.smartwebtest.casework.CaseService;
import com.graduation.smartwebtest.project.ProjectResponse;
import com.graduation.smartwebtest.project.ProjectService;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 测试场景：项目下的有序阶段，阶段可引用用例或清空浏览器会话。 */
@Service
public class ScenarioService {
    public static final List<String> STAGE_TYPES = List.of("CASE", "RESET");
    public static final List<String> FAILURE_POLICIES = List.of("STOP", "CONTINUE");
    private static final int MAX_STAGES = 20;

    private final JdbcTemplate jdbc;
    private final ProjectService projects;
    private final CaseService cases;
    private final AuditService audit;

    public ScenarioService(JdbcTemplate jdbc, ProjectService projects, CaseService cases, AuditService audit) {
        this.jdbc = jdbc;
        this.projects = projects;
        this.cases = cases;
        this.audit = audit;
    }

    public record StageInput(String type, String caseId, String failurePolicy) {}
    public record StageView(int index, String type, String caseId, String caseTitle, String failurePolicy) {}
    public record ScenarioRequest(String name, String description, List<StageInput> stages) {}
    public record ScenarioView(String id, String projectId, String name, String description,
                               String status, List<StageView> stages,
                               Instant createdAt, Instant updatedAt) {}

    public List<ScenarioView> list(long projectId) {
        ProjectResponse project = projects.get(projectId);
        return jdbc.query("SELECT * FROM test_scenario WHERE project_id=? ORDER BY updated_at DESC, id DESC",
            (rs, n) -> view(rs.getLong("id"), rs.getString("project_id"), rs.getString("name"),
                rs.getString("description"), rs.getString("status"),
                toInstant(rs.getObject("created_at", LocalDateTime.class)),
                toInstant(rs.getObject("updated_at", LocalDateTime.class))), projectId);
    }

    public ScenarioView get(long scenarioId) {
        Map<String, Object> row = jdbc.query("SELECT * FROM test_scenario WHERE id=?", rs -> {
            if (!rs.next()) return null;
            Map<String, Object> values = new LinkedHashMap<>();
            values.put("id", rs.getLong("id"));
            values.put("project_id", rs.getString("project_id"));
            values.put("name", rs.getString("name"));
            values.put("description", rs.getString("description"));
            values.put("status", rs.getString("status"));
            values.put("created_at", rs.getObject("created_at", LocalDateTime.class));
            values.put("updated_at", rs.getObject("updated_at", LocalDateTime.class));
            return values;
        }, scenarioId);
        if (row == null) throw new ApiException(HttpStatus.NOT_FOUND, "SCENARIO_NOT_FOUND", "测试场景不存在");
        long projectId = Long.parseLong((String) row.get("project_id"));
        projects.get(projectId);
        return view(scenarioId, (String) row.get("project_id"), (String) row.get("name"),
            (String) row.get("description"), (String) row.get("status"),
            toInstant((LocalDateTime) row.get("created_at")),
            toInstant((LocalDateTime) row.get("updated_at")));
    }

    @Transactional
    public ScenarioView create(long projectId, ScenarioRequest request) {
        ProjectResponse project = projects.get(projectId);
        if (!"ACTIVE".equals(project.status())) {
            throw new ApiException(HttpStatus.CONFLICT, "PROJECT_ARCHIVED", "已归档项目不能创建场景");
        }
        String name = name(request.name());
        List<StageInput> stages = normalizeStages(projectId, request.stages());
        GeneratedKeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            var statement = connection.prepareStatement(
                "INSERT INTO test_scenario(project_id,name,description,status,created_at,updated_at) " +
                "VALUES (?,?,?,'ACTIVE',UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))",
                java.sql.Statement.RETURN_GENERATED_KEYS);
            statement.setLong(1, projectId);
            statement.setString(2, name);
            statement.setString(3, description(request.description()));
            return statement;
        }, keys);
        long id = keys.getKey().longValue();
        insertStages(id, stages);
        audit.record("SCENARIO_CREATE", "SCENARIO", id, "创建测试场景：" + name);
        return get(id);
    }

    @Transactional
    public ScenarioView update(long scenarioId, ScenarioRequest request) {
        ScenarioView current = get(scenarioId);
        if ("ARCHIVED".equals(current.status())) {
            throw new ApiException(HttpStatus.CONFLICT, "SCENARIO_ARCHIVED", "已归档场景不能修改");
        }
        long projectId = Long.parseLong(current.projectId());
        String name = name(request.name());
        List<StageInput> stages = normalizeStages(projectId, request.stages());
        jdbc.update("UPDATE test_scenario SET name=?, description=?, updated_at=UTC_TIMESTAMP(3) " +
            "WHERE id=? AND status='ACTIVE'", name, description(request.description()), scenarioId);
        jdbc.update("DELETE FROM scenario_stage WHERE scenario_id=?", scenarioId);
        insertStages(scenarioId, stages);
        audit.record("SCENARIO_UPDATE", "SCENARIO", scenarioId, "更新测试场景：" + name);
        return get(scenarioId);
    }

    @Transactional
    public ScenarioView archive(long scenarioId) {
        ScenarioView current = get(scenarioId);
        jdbc.update("UPDATE test_scenario SET status='ARCHIVED', updated_at=UTC_TIMESTAMP(3) " +
            "WHERE id=? AND status='ACTIVE'", scenarioId);
        audit.record("SCENARIO_ARCHIVE", "SCENARIO", scenarioId, "归档测试场景：" + current.name());
        return get(scenarioId);
    }

    private void insertStages(long scenarioId, List<StageInput> stages) {
        int index = 0;
        for (StageInput stage : stages) {
            index++;
            Long caseId = stage.caseId() == null ? null : Long.parseLong(stage.caseId());
            jdbc.update("INSERT INTO scenario_stage(scenario_id,stage_index,stage_type,case_id," +
                    "failure_policy,created_at) VALUES (?,?,?,?,?,UTC_TIMESTAMP(3))",
                scenarioId, index, stage.type(), caseId, stage.failurePolicy());
        }
    }

    private List<StageInput> normalizeStages(long projectId, List<StageInput> input) {
        if (input == null || input.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "场景至少需要一个阶段");
        }
        if (input.size() > MAX_STAGES) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "场景最多 " + MAX_STAGES + " 个阶段");
        }
        List<StageInput> stages = new ArrayList<>();
        for (StageInput stage : input) {
            String type = stage == null || stage.type() == null ? "" : stage.type().trim().toUpperCase(Locale.ROOT);
            String policy = stage == null || stage.failurePolicy() == null ? "STOP"
                : stage.failurePolicy().trim().toUpperCase(Locale.ROOT);
            if (!STAGE_TYPES.contains(type)) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "阶段类型不合法：" + type);
            }
            if (!FAILURE_POLICIES.contains(policy)) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "失败策略不合法：" + policy);
            }
            if ("RESET".equals(type)) {
                stages.add(new StageInput(type, null, policy));
                continue;
            }
            if (stage.caseId() == null || stage.caseId().isBlank()) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "CASE 阶段必须选择用例");
            }
            long caseId;
            try { caseId = Long.parseLong(stage.caseId().trim()); }
            catch (NumberFormatException error) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "用例编号不合法");
            }
            CaseResponse testCase = cases.get(caseId);
            if (!"READY".equals(testCase.status())) {
                throw new ApiException(HttpStatus.CONFLICT, "CASE_NOT_READY",
                    "场景只能引用审核通过的用例：#" + caseId + " " + testCase.title());
            }
            if (!String.valueOf(projectId).equals(testCase.projectId())) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "用例不属于当前项目");
            }
            stages.add(new StageInput(type, String.valueOf(caseId), policy));
        }
        return stages;
    }

    private ScenarioView view(long id, String projectId, String name, String description, String status,
                              Instant createdAt, Instant updatedAt) {
        List<StageView> stages = jdbc.query("SELECT s.*, c.title AS case_title FROM scenario_stage s " +
                "LEFT JOIN test_case c ON c.id = s.case_id WHERE s.scenario_id=? ORDER BY s.stage_index",
            (rs, n) -> new StageView(rs.getInt("stage_index"), rs.getString("stage_type"),
                rs.getObject("case_id") == null ? null : Long.toString(rs.getLong("case_id")),
                rs.getString("case_title"), rs.getString("failure_policy")), id);
        return new ScenarioView(Long.toString(id), projectId, name, description, status, stages,
            createdAt, updatedAt);
    }

    private static String name(String value) {
        String name = value == null ? "" : value.trim();
        if (name.isBlank() || name.length() > 150) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "场景名称不合法");
        }
        return name;
    }

    private static String description(String value) {
        if (value == null) return null;
        String text = value.trim();
        return text.isBlank() ? null : text.length() > 500 ? text.substring(0, 500) : text;
    }

    private static Instant toInstant(LocalDateTime value) {
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }
}
