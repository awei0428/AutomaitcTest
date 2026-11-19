package com.graduation.smartwebtest.casework;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import com.graduation.smartwebtest.casework.CaseConversation.Turn;

public record CaseGenerateRequest(
    @NotBlank @Size(max = 2000) String requirementText,
    Integer maxCases,
    @Size(max = 512) String pagePath,
    @Size(max = 12) List<@NotNull @Valid Turn> history,
    @Size(max = 2) List<@NotBlank @Size(max = 512) String> additionalPages
) {}
