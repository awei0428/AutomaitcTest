package com.graduation.smartwebtest.casework.design;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 两两组合（pairwise）生成器：贪心覆盖所有参数值对，保证每一对取值至少出现在一行，
 * 行数明显少于全排列。参数与值顺序固定，结果可复现。
 */
public final class PairwiseGenerator {
    private PairwiseGenerator() {}

    public record Param(String name, List<String> values) {}

    public static List<Map<String, String>> generate(List<Param> params) {
        if (params == null || params.isEmpty()) return List.of();
        for (Param param : params) {
            if (param.values() == null || param.values().isEmpty()) {
                throw new IllegalArgumentException("参数 " + param.name() + " 没有可选值");
            }
        }
        int count = params.size();
        if (count == 1) {
            List<Map<String, String>> rows = new ArrayList<>();
            for (String value : params.get(0).values()) {
                rows.add(Map.of(params.get(0).name(), value));
            }
            return rows;
        }

        Set<String> uncovered = new LinkedHashSet<>();
        for (int i = 0; i < count; i++) {
            for (int j = i + 1; j < count; j++) {
                for (String left : params.get(i).values()) {
                    for (String right : params.get(j).values()) {
                        uncovered.add(pairKey(i, left, j, right));
                    }
                }
            }
        }

        List<Map<String, String>> rows = new ArrayList<>();
        while (!uncovered.isEmpty()) {
            String[] chosen = new String[count];
            for (int index = 0; index < count; index++) {
                String best = null;
                int bestGain = -1;
                for (String value : params.get(index).values()) {
                    int gain = 0;
                    for (int other = 0; other < count; other++) {
                        if (other == index) continue;
                        if (other < index) {
                            if (uncovered.contains(pairKey(other, chosen[other], index, value))) gain++;
                        } else {
                            for (String otherValue : params.get(other).values()) {
                                if (uncovered.contains(pairKey(index, value, other, otherValue))) gain++;
                            }
                        }
                    }
                    if (gain > bestGain) {
                        bestGain = gain;
                        best = value;
                    }
                }
                chosen[index] = best;
            }
            Map<String, String> row = new LinkedHashMap<>();
            for (int i = 0; i < count; i++) row.put(params.get(i).name(), chosen[i]);
            rows.add(row);
            for (int i = 0; i < count; i++) {
                for (int j = i + 1; j < count; j++) {
                    uncovered.remove(pairKey(i, chosen[i], j, chosen[j]));
                }
            }
            if (rows.size() > 10_000) throw new IllegalStateException("pairwise 生成行数异常");
        }
        return rows;
    }

    private static String pairKey(int leftIndex, String left, int rightIndex, String right) {
        return leftIndex + "\u0001" + left + "\u0001" + rightIndex + "\u0001" + right;
    }
}
