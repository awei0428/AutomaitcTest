package com.graduation.smartwebtest.guide;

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
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 测试向导：把 MCP 生成/审核的用例按测试顺序组织成可阅读、可导出的向导。 */
@Service
public class TestGuideService {
    private static final int MAX_NODES = 50;
    private final JdbcTemplate jdbc;
    private final ProjectService projects;
    private final CaseService cases;
    private final AuditService audit;

    public TestGuideService(JdbcTemplate jdbc, ProjectService projects, CaseService cases, AuditService audit) {
        this.jdbc = jdbc;
        this.projects = projects;
        this.cases = cases;
        this.audit = audit;
    }

    public List<GuideView> list(long projectId) {
        projects.get(projectId);
        List<Long> ids = jdbc.queryForList(
            "SELECT id FROM test_guide WHERE project_id=? AND status='ACTIVE' ORDER BY updated_at DESC, id DESC",
            Long.class, projectId);
        List<GuideView> guides = new ArrayList<>();
        for (Long id : ids) guides.add(view(id));
        return guides;
    }

    public GuideView get(long guideId) {
        return view(guideId);
    }

    @Transactional
    public GuideView create(long projectId, GuideRequest request) {
        return create(projectId, request, "MANUAL");
    }

    @Transactional
    public GuideView create(long projectId, GuideRequest request, String source) {
        ProjectResponse project = projects.get(projectId);
        if (!"ACTIVE".equals(project.status())) {
            throw new ApiException(HttpStatus.CONFLICT, "PROJECT_ARCHIVED", "已归档项目不能创建测试向导");
        }
        String name = normalizeName(request);
        List<Long> caseIds = normalizeCaseIds(projectId, request);
        GeneratedKeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            var statement = connection.prepareStatement(
                "INSERT INTO test_guide(project_id,name,description,source,status,created_at,updated_at) " +
                "VALUES (?,?,?,?,'ACTIVE',UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))",
                java.sql.Statement.RETURN_GENERATED_KEYS);
            statement.setLong(1, projectId);
            statement.setString(2, name);
            statement.setString(3, description(request));
            statement.setString(4, source == null ? "MANUAL" : source);
            return statement;
        }, keys);
        long id = keys.getKey().longValue();
        insertNodes(id, caseIds);
        audit.record("TEST_GUIDE_CREATE", "TEST_GUIDE", id,
            "创建测试向导：" + name + "（" + caseIds.size() + " 个步骤）");
        return view(id);
    }

    @Transactional
    public GuideView update(long guideId, GuideRequest request) {
        GuideView current = view(guideId);
        if (!"ACTIVE".equals(current.status())) {
            throw new ApiException(HttpStatus.CONFLICT, "TEST_GUIDE_ARCHIVED", "已归档测试向导不能修改");
        }
        long projectId = Long.parseLong(current.projectId());
        String name = normalizeName(request);
        List<Long> caseIds = normalizeCaseIds(projectId, request);
        jdbc.update("UPDATE test_guide SET name=?, description=?, updated_at=UTC_TIMESTAMP(3) " +
            "WHERE id=? AND status='ACTIVE'", name, description(request), guideId);
        jdbc.update("DELETE FROM test_guide_node WHERE guide_id=?", guideId);
        insertNodes(guideId, caseIds);
        audit.record("TEST_GUIDE_UPDATE", "TEST_GUIDE", guideId,
            "更新测试向导：" + name + "（" + caseIds.size() + " 个步骤）");
        return view(guideId);
    }

    @Transactional
    public GuideView archive(long guideId) {
        GuideView current = view(guideId);
        jdbc.update("UPDATE test_guide SET status='ARCHIVED', updated_at=UTC_TIMESTAMP(3) " +
            "WHERE id=? AND status='ACTIVE'", guideId);
        audit.record("TEST_GUIDE_ARCHIVE", "TEST_GUIDE", guideId, "归档测试向导：" + current.name());
        return view(guideId);
    }

    private void insertNodes(long guideId, List<Long> caseIds) {
        int seq = 0;
        for (Long caseId : caseIds) {
            seq++;
            jdbc.update("INSERT INTO test_guide_node(guide_id,seq,case_id,created_at) " +
                "VALUES (?,?,?,UTC_TIMESTAMP(3))", guideId, seq, caseId);
        }
    }

    private GuideView view(long guideId) {
        Map<String, Object> row = jdbc.query("SELECT * FROM test_guide WHERE id=?", rs -> {
            if (!rs.next()) return null;
            Map<String, Object> values = new LinkedHashMap<>();
            values.put("id", rs.getLong("id"));
            values.put("project_id", rs.getLong("project_id"));
            values.put("name", rs.getString("name"));
            values.put("description", rs.getString("description"));
            values.put("source", rs.getString("source"));
            values.put("status", rs.getString("status"));
            values.put("created_at", rs.getObject("created_at", LocalDateTime.class));
            values.put("updated_at", rs.getObject("updated_at", LocalDateTime.class));
            return values;
        }, guideId);
        if (row == null) throw new ApiException(HttpStatus.NOT_FOUND, "TEST_GUIDE_NOT_FOUND", "测试向导不存在");
        long projectId = (Long) row.get("project_id");
        projects.get(projectId);
        List<Long> caseIds = jdbc.queryForList(
            "SELECT case_id FROM test_guide_node WHERE guide_id=? ORDER BY seq", Long.class, guideId);
        List<GuideNode> nodes = new ArrayList<>();
        int seq = 0;
        for (Long caseId : caseIds) {
            seq++;
            CaseResponse testCase = cases.get(caseId);
            nodes.add(new GuideNode(seq, testCase.id(), testCase.title(), testCase.status(),
                testCase.coverage(), testCase.pagePath(), testCase.requirementText(), testCase.steps(),
                testCase.testData() == null ? List.of() : testCase.testData(),
                testCase.dataSets() == null ? List.of() : testCase.dataSets()));
        }
        return new GuideView(Long.toString(guideId), Long.toString(projectId),
            (String) row.get("name"), (String) row.get("description"), (String) row.get("source"),
            (String) row.get("status"), nodes,
            toInstant((LocalDateTime) row.get("created_at")),
            toInstant((LocalDateTime) row.get("updated_at")));
    }

    private String normalizeName(GuideRequest request) {
        if (request == null) throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "请求不能为空");
        String name = request.name() == null ? "" : request.name().trim();
        if (name.isBlank() || name.length() > 150) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "向导名称不能为空且不超过 150 字");
        }
        return name;
    }

    private String description(GuideRequest request) {
        if (request.description() == null) return null;
        String text = request.description().trim();
        return text.isBlank() ? null : text.length() > 500 ? text.substring(0, 500) : text;
    }

    private List<Long> normalizeCaseIds(long projectId, GuideRequest request) {
        if (request.caseIds() == null || request.caseIds().isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "测试向导至少需要一个用例");
        }
        if (request.caseIds().size() > MAX_NODES) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "测试向导最多 " + MAX_NODES + " 个步骤");
        }
        List<Long> ids = new ArrayList<>();
        for (String raw : request.caseIds()) {
            long caseId;
            try { caseId = Long.parseLong(raw == null ? "" : raw.trim()); }
            catch (NumberFormatException error) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "用例编号不合法：" + raw);
            }
            CaseResponse testCase = cases.get(caseId);
            if (!String.valueOf(projectId).equals(testCase.projectId())) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR",
                    "用例 #" + caseId + " 不属于当前项目");
            }
            if ("ARCHIVED".equals(testCase.status())) {
                throw new ApiException(HttpStatus.CONFLICT, "CASE_ARCHIVED",
                    "用例 #" + caseId + " 已归档，不能加入测试向导");
            }
            ids.add(caseId);
        }
        return ids;
    }

    private static Instant toInstant(LocalDateTime value) {
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }
}
