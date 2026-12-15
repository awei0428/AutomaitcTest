package com.graduation.smartwebtest.casework;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.Map;

/** 一组测试数据：name 用于报告，values 以 testData.ref 为键覆盖默认值。 */
public record CaseDataSet(
    @Size(max = 120) String name,
    @NotNull @Size(max = 30) Map<String, String> values
) {}
