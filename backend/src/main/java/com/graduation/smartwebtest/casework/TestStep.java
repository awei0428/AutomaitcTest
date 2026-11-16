package com.graduation.smartwebtest.casework;

import com.fasterxml.jackson.databind.JsonNode;

public record TestStep(String action, String targetElementId, JsonNode params, JsonNode expected) {}
