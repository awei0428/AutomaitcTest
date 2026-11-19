package com.graduation.smartwebtest.casework;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CaseGenerateRequest(
    @NotBlank @Size(max = 2000) String requirementText,
    Integer maxCases,
    String pagePath
) {}
