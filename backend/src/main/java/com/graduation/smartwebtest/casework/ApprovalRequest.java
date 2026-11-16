package com.graduation.smartwebtest.casework;

import jakarta.validation.constraints.Min;

public record ApprovalRequest(@Min(1) int version) {}
