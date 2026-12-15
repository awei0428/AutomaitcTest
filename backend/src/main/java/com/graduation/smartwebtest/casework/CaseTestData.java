package com.graduation.smartwebtest.casework;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 用例级测试数据：ref 与步骤里的 secretRef 对应，value 为建议值（可为空表示需人工填写）。
 * sensitive=true 时前端按密码框展示；运行时仍会脱敏日志。
 */
public record CaseTestData(
    @NotBlank @Pattern(regexp = "(RUN_INPUT_|TEST_SECRET_)[A-Z0-9_]{1,48}") @Size(max = 64) String ref,
    @Size(max = 120) String label,
    @Size(max = 500) String value,
    Boolean sensitive,
    @Size(max = 300) String description
) {}
