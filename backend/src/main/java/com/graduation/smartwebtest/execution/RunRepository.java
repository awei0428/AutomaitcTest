package com.graduation.smartwebtest.execution;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.graduation.smartwebtest.casework.CaseResponse;
import com.graduation.smartwebtest.project.PageResponse;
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
public class RunRepository {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final RowMapper<RunResponse> runMapper = (rs, row) -> new RunResponse(
        Long.toString(rs.getLong("id")), Long.toString(rs.getLong("project_id")),
        Long.toString(rs.getLong("case_id")), rs.getInt("case_version"), rs.getString("status"),
        rs.getInt("passed_count"), rs.getInt("failed_count"), rs.getString("failure_reason"),
        time(rs.getObject("created_at", LocalDateTime.class)),
        time(rs.getObject("started_at", LocalDateTime.class)),
        time(rs.getObject("finished_at", LocalDateTime.class)),
        rs.getBoolean("visible_browser"), rs.getInt("total_steps"),
        rs.getString("run_group"), rs.getString("data_set_name"));

    public RunRepository(JdbcTemplate jdbc, ObjectMapper json) { this.jdbc = jdbc; this.json = json; }

    public long queue(CaseResponse testCase, boolean visibleBrowser,
                      java.util.Map<String, String> resolvedInputs, String runGroup, String dataSetName) {
        String caseJson;
        try { caseJson = json.writeValueAsString(testCase); }
        catch (JsonProcessingException exception) { throw new IllegalStateException("用例快照保存失败", exception); }
        String inputsJson;
        try { inputsJson = json.writeValueAsString(resolvedInputs); }
        catch (JsonProcessingException exception) { throw new IllegalStateException("测试数据保存失败", exception); }
        GeneratedKeyHolder key = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO test_run(project_id, case_id, case_version, case_snapshot, status, created_at, " +
                "visible_browser, total_steps, resolved_inputs, run_group, data_set_name) " +
                "VALUES (?, ?, ?, ?, 'QUEUED', UTC_TIMESTAMP(3), ?, ?, ?, ?, ?)", Statement.RETURN_GENERATED_KEYS);
            statement.setLong(1, Long.parseLong(testCase.projectId()));
            statement.setLong(2, Long.parseLong(testCase.id()));
            statement.setInt(3, testCase.version());
            statement.setString(4, caseJson);
            statement.setBoolean(5, visibleBrowser);
            statement.setInt(6, testCase.steps().size());
            statement.setString(7, inputsJson);
            statement.setString(8, runGroup);
            statement.setString(9, dataSetName);
            return statement;
        }, key);
        return key.getKey().longValue();
    }

    public java.util.List<RunResponse> listByGroup(String runGroup) {
        return jdbc.query("SELECT * FROM test_run WHERE run_group=? ORDER BY id", runMapper, runGroup);
    }

    public java.util.Optional<String> latestResolvedInput(long caseId, String ref) {
        java.util.List<String> values = jdbc.queryForList(
            "SELECT JSON_UNQUOTE(JSON_EXTRACT(resolved_inputs, ?)) FROM test_run " +
                "WHERE case_id = ? AND resolved_inputs IS NOT NULL ORDER BY id DESC LIMIT 50",
            String.class, "$.\"" + ref + "\"", caseId);
        return values.stream().filter(value -> value != null && !value.isBlank()).findFirst();
    }

    public java.util.Map<String, String> resolvedInputs(long runId) {
        String jsonText = jdbc.query("SELECT resolved_inputs FROM test_run WHERE id = ?", rs -> {
            if (!rs.next()) return null;
            return rs.getString(1);
        }, runId);
        if (jsonText == null || jsonText.isBlank()) return java.util.Map.of();
        try {
            return json.readValue(jsonText, new com.fasterxml.jackson.core.type.TypeReference<java.util.Map<String, String>>() {});
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("测试数据读取失败", exception);
        }
    }

    public Optional<RunResponse> find(long id) {
        return jdbc.query("SELECT * FROM test_run WHERE id = ?", runMapper, id).stream().findFirst();
    }

    public PageResponse<RunResponse> list(long projectId, int page, int size) {
        List<RunResponse> rows = jdbc.query("SELECT * FROM test_run WHERE project_id = ? " +
            "ORDER BY created_at DESC, id DESC LIMIT ? OFFSET ?", runMapper,
            projectId, size, (page - 1) * size);
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM test_run WHERE project_id = ?",
            Long.class, projectId);
        return new PageResponse<>(rows, page, size, total == null ? 0 : total);
    }

    public void start(long id) {
        jdbc.update("UPDATE test_run SET status = 'RUNNING', started_at = UTC_TIMESTAMP(3) " +
            "WHERE id = ? AND status = 'QUEUED'", id);
    }

    @Transactional
    public void recoverInterrupted() {
        jdbc.update("INSERT INTO test_report(run_id, summary, generated_at) " +
            "SELECT id, '服务重启，任务已中断', UTC_TIMESTAMP(3) FROM test_run " +
            "WHERE status IN ('QUEUED', 'RUNNING') AND id NOT IN (SELECT run_id FROM test_report)");
        jdbc.update("UPDATE test_run SET status = 'FAILED', " +
            "passed_count = (SELECT COUNT(*) FROM test_step_result WHERE run_id = test_run.id " +
            "AND status = 'PASSED'), " +
            "failed_count = (SELECT COUNT(*) FROM test_step_result " +
            "WHERE run_id = test_run.id AND status = 'FAILED'), " +
            "failure_reason = '服务重启，任务已中断', finished_at = UTC_TIMESTAMP(3) " +
            "WHERE status IN ('QUEUED', 'RUNNING')");
    }

    public void addStep(long runId, int index, String action, String targetId,
                        String status, long durationMs, String message, String screenshotName,
                        String pageUrl, String expectedSummary, String actualSummary, String failureStage) {
        jdbc.update("INSERT INTO test_step_result(run_id, step_index, action, target_element_id, " +
            "status, duration_ms, message, screenshot_name, page_url, expected_summary, " +
            "actual_summary, failure_stage, created_at) " +
            "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, UTC_TIMESTAMP(3))",
            runId, index, action, targetId, status, durationMs, message, screenshotName,
            pageUrl, expectedSummary, actualSummary, failureStage);
    }

    public List<StepResult> steps(long runId) {
        return jdbc.query("SELECT * FROM test_step_result WHERE run_id = ? ORDER BY step_index",
            (rs, row) -> {
                String screenshotName = rs.getString("screenshot_name");
                return new StepResult(rs.getInt("step_index"), rs.getString("action"),
                    rs.getString("target_element_id"), rs.getString("status"),
                    rs.getLong("duration_ms"), rs.getString("message"),
                    screenshotName == null ? null : "/api/v1/runs/" + runId +
                        "/screenshots/" + screenshotName,
                    time(rs.getObject("created_at", LocalDateTime.class)),
                    rs.getString("page_url"), rs.getString("expected_summary"),
                    rs.getString("actual_summary"), rs.getString("failure_stage"));
            }, runId);
    }

    @Transactional
    public void finish(long id, int passed, int failed, String reason, String summary) {
        finish(id, passed, failed, reason, summary, false);
    }

    @Transactional
    public void finish(long id, int passed, int failed, String reason, String summary, boolean cancelled) {
        jdbc.update("UPDATE test_run SET status = ?, passed_count = ?, failed_count = ?, " +
            "failure_reason = ?, finished_at = UTC_TIMESTAMP(3) WHERE id = ?",
            cancelled ? "CANCELLED" : reason == null && failed == 0 ? "PASSED" : "FAILED",
            passed, failed, reason, id);
        jdbc.update("INSERT INTO test_report(run_id, summary, generated_at) " +
            "VALUES (?, ?, UTC_TIMESTAMP(3))", id, summary);
    }

    public Optional<ReportResponse> report(long id) {
        RunResponse run = find(id).orElse(null);
        if (run == null) return Optional.empty();
        String snapshotJson = jdbc.queryForObject("SELECT case_snapshot FROM test_run WHERE id=?", String.class, id);
        CaseResponse caseSnapshot = null;
        if (snapshotJson != null) {
            try { caseSnapshot = json.readValue(snapshotJson, CaseResponse.class); }
            catch (JsonProcessingException error) { throw new IllegalStateException("用例执行快照无法读取", error); }
        }
        String[] currentCase = caseSnapshot == null ? jdbc.queryForObject(
            "SELECT title,page_path FROM test_case WHERE id=?", (rs, n) ->
                new String[] { rs.getString(1), rs.getString(2) }, Long.parseLong(run.caseId())) : null;
        String caseTitle = caseSnapshot == null ? currentCase[0] : caseSnapshot.title();
        String pagePath = caseSnapshot == null ? currentCase[1] : caseSnapshot.pagePath();
        String projectName = jdbc.queryForObject("SELECT name FROM test_project WHERE id=?", String.class,
            Long.parseLong(run.projectId()));
        String targetUrl = jdbc.queryForObject("SELECT base_url FROM test_project WHERE id=?", String.class,
            Long.parseLong(run.projectId()));
        return jdbc.query("SELECT summary, generated_at, ai_analysis, analysis_status, " +
                "mail_status, mail_recipient, mail_error, mail_sent_at FROM test_report " +
                "JOIN test_run ON test_run.id = test_report.run_id WHERE run_id = ?",
            (rs, row) -> new ReportResponse(run, rs.getString("summary"),
                time(rs.getObject("generated_at", LocalDateTime.class)), steps(id),
                rs.getString("ai_analysis"), rs.getString("analysis_status"),
                projectName, caseTitle, pagePath, targetUrl, resolvedInputs(id),
                rs.getString("mail_status"), rs.getString("mail_recipient"),
                rs.getString("mail_error"), time(rs.getObject("mail_sent_at", LocalDateTime.class))), id)
            .stream().findFirst();
    }

    public void updateAnalysis(long runId, String status, String analysis) {
        jdbc.update("UPDATE test_report SET analysis_status=?, ai_analysis=? WHERE run_id=?",
            status, analysis, runId);
    }

    public void recoverInterruptedAnalyses() {
        jdbc.update("UPDATE test_report SET analysis_status='FAILED' " +
            "WHERE analysis_status IN ('PENDING','RUNNING')");
    }

    private static java.time.Instant time(LocalDateTime value) {
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }
}
