package com.graduation.smartwebtest.dom;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record DomScanRequest(@NotBlank @Size(max = 512) String pagePath) {}
