package com.graduation.smartwebtest.casework;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

public record CaseUpdateRequest(
    @NotBlank @Size(max = 150) String title,
    @NotBlank @Size(max = 2000) String requirementText,
    @NotNull @Size(min = 1, max = 30) List<TestStep> steps,
    @Valid @Size(max = 30) List<CaseTestData> testData,
    @Valid @Size(max = 20) List<CaseDataSet> dataSets,
    @Min(1) int version
) {}
