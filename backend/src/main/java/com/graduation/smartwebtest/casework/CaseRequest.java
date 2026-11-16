package com.graduation.smartwebtest.casework;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

public record CaseRequest(
    @NotBlank @Size(max = 150) String title,
    @NotBlank @Size(max = 2000) String requirementText,
    @NotBlank @Size(max = 512) String pagePath,
    @NotNull @Size(min = 1, max = 30) List<TestStep> steps
) {}
