package com.graduation.smartwebtest.casework;

import jakarta.validation.constraints.Size;
import java.util.List;

/** 用例覆盖元数据；由 MCP Agent 或平台按测试设计规则填写，可全部为空。 */
public record CaseCoverage(
    @Size(max = 32) String caseType,
    @Size(max = 40) String technique,
    @Size(max = 8) String priority,
    @Size(max = 10) List<@Size(max = 40) String> tags
) {}
