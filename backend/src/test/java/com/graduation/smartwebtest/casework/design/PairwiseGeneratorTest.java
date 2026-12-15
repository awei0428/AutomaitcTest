package com.graduation.smartwebtest.casework.design;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class PairwiseGeneratorTest {
    @Test
    void coversEveryValuePairWithFewerRowsThanCartesianProduct() {
        List<PairwiseGenerator.Param> params = List.of(
            new PairwiseGenerator.Param("email", List.of("empty", "invalid", "valid")),
            new PairwiseGenerator.Param("password", List.of("short", "long", "empty")),
            new PairwiseGenerator.Param("remember", List.of("on", "off")));
        List<Map<String, String>> rows = PairwiseGenerator.generate(params);
        int product = 3 * 3 * 2;
        assertTrue(rows.size() < product);
        Set<String> pairs = new HashSet<>();
        for (int i = 0; i < params.size(); i++) {
            for (int j = i + 1; j < params.size(); j++) {
                for (String left : params.get(i).values()) {
                    for (String right : params.get(j).values()) {
                        pairs.add(params.get(i).name() + "=" + left + "|" + params.get(j).name() + "=" + right);
                    }
                }
            }
        }
        for (Map<String, String> row : rows) {
            for (int i = 0; i < params.size(); i++) {
                for (int j = i + 1; j < params.size(); j++) {
                    pairs.remove(params.get(i).name() + "=" + row.get(params.get(i).name()) + "|" +
                        params.get(j).name() + "=" + row.get(params.get(j).name()));
                }
            }
        }
        assertTrue(pairs.isEmpty(), "还有未覆盖的值对：" + pairs);
        assertTrue(rows.size() >= 3);
    }

    @Test
    void handlesSingleParameter() {
        List<Map<String, String>> rows = PairwiseGenerator.generate(
            List.of(new PairwiseGenerator.Param("only", List.of("a", "b"))));
        assertEquals(2, rows.size());
        assertEquals("a", rows.get(0).get("only"));
    }
}
