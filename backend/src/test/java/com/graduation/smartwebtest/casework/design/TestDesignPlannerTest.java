package com.graduation.smartwebtest.casework.design;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.graduation.smartwebtest.casework.CaseRequest;
import com.graduation.smartwebtest.dom.DomElement;
import com.graduation.smartwebtest.dom.DomScanResponse;
import com.graduation.smartwebtest.dom.LocatorCandidate;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class TestDesignPlannerTest {
    private DomScanResponse snapshot() {
        DomElement email = new DomElement("E001", "input", "email", "textbox", "email", "email",
            "Email", "Email", "Email", null, null, List.of(),
            List.of(new LocatorCandidate("id", "email", null, true)), null, null, true, null, null);
        DomElement password = new DomElement("E002", "input", "password", "textbox", "password", "password",
            "Password", "Password", "Password", null, null, List.of(),
            List.of(new LocatorCandidate("id", "password", null, true)), 20, 8, true, null, null);
        DomElement submit = new DomElement("E003", "input", "submit", "button", "submit", null,
            null, null, "Sign in", null, null, List.of(),
            List.of(new LocatorCandidate("id", "submit", null, true)), null, null, null, null, null);
        return new DomScanResponse("http://localhost:8088/login", "/login", Instant.now(),
            List.of(email, password, submit), false, 3, 0);
    }

    @Test
    void boundaryCasesContainCoverageAndTestData() {
        TestDesignPlanner planner = new TestDesignPlanner();
        List<CaseRequest> cases = planner.plan(snapshot(), List.of("BOUNDARY"), 30);
        assertFalse(cases.isEmpty());
        assertTrue(cases.stream().allMatch(item -> "BOUNDARY".equals(item.coverage().technique())));
        assertTrue(cases.stream().allMatch(item -> item.testData() != null && !item.testData().isEmpty()));
        assertTrue(cases.stream().anyMatch(item -> item.title().contains("边界值")));
        assertTrue(cases.stream().anyMatch(item -> "RUN_INPUT_EMAIL".equals(item.testData().get(0).ref())));
    }

    @Test
    void pairwiseCasesAreGeneratedAndValidateShape() {
        TestDesignPlanner planner = new TestDesignPlanner();
        List<CaseRequest> cases = planner.plan(snapshot(), List.of("PAIRWISE"), 30);
        assertFalse(cases.isEmpty());
        assertTrue(cases.stream().allMatch(item -> "PAIRWISE".equals(item.coverage().technique())));
        assertTrue(cases.stream().allMatch(item -> item.steps().size() >= 3));
        assertTrue(cases.stream().allMatch(item -> item.pagePath().equals("/login")));
    }
}
