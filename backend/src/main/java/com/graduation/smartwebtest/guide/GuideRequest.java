package com.graduation.smartwebtest.guide;

import java.util.List;

/** 测试向导：按顺序引用用例。 */
public record GuideRequest(String name, String description, List<String> caseIds) {}
