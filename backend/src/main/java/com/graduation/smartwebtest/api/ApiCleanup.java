package com.graduation.smartwebtest.api;

import java.util.Map;

/** 接口用例执行后的清理请求（可选）。 */
public record ApiCleanup(String method, String path, Map<String, String> headers,
                         Map<String, String> query, String body) {}
