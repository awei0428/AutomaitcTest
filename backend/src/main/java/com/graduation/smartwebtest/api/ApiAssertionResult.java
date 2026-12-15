package com.graduation.smartwebtest.api;

public record ApiAssertionResult(int index, String type, String path, String expected,
                                 String actual, boolean passed, String message) {}
