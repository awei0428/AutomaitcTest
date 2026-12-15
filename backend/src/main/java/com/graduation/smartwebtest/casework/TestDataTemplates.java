package com.graduation.smartwebtest.casework;

import java.security.SecureRandom;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 测试数据模板：{{randomEmail}}、{{uuid}}、{{timestamp}}、{{randomInt:1:100}}、
 * {{randomString:12}}、{{lastRun:用例ID:RUN_INPUT_X}}。
 * 每次运行解析一次，同一用例内的步骤复用同一个值。
 */
public final class TestDataTemplates {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Pattern TOKEN = Pattern.compile("\\{\\{\\s*([^{}]+?)\\s*\\}\\}");
    private static final char[] ALNUM = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789".toCharArray();

    private TestDataTemplates() {}

    public static String resolve(String value, Function<String, String> lastRunResolver) {
        if (value == null || !value.contains("{{")) return value;
        Matcher matcher = TOKEN.matcher(value);
        StringBuffer output = new StringBuffer();
        while (matcher.find()) {
            String token = matcher.group(1).trim();
            matcher.appendReplacement(output, Matcher.quoteReplacement(resolveToken(token, lastRunResolver)));
        }
        matcher.appendTail(output);
        return output.toString();
    }

    private static String resolveToken(String token, Function<String, String> lastRunResolver) {
        if (token.equals("randomEmail")) {
            return "webtest." + hex(8) + "@example.com";
        }
        if (token.equals("uuid")) {
            return UUID.randomUUID().toString();
        }
        if (token.equals("timestamp")) {
            return Long.toString(System.currentTimeMillis());
        }
        if (token.startsWith("randomString:")) {
            int length = parseNumber(token.substring("randomString:".length()), 1, 64);
            StringBuilder text = new StringBuilder(length);
            for (int i = 0; i < length; i++) text.append(ALNUM[RANDOM.nextInt(ALNUM.length)]);
            return text.toString();
        }
        if (token.startsWith("randomInt:")) {
            String[] parts = token.substring("randomInt:".length()).split(":", -1);
            if (parts.length != 2) throw new IllegalArgumentException("randomInt 需要 min:max");
            int min = parseNumber(parts[0], -1_000_000_000, 1_000_000_000);
            int max = parseNumber(parts[1], -1_000_000_000, 1_000_000_000);
            if (min > max) throw new IllegalArgumentException("randomInt 的 min 不能大于 max");
            return Integer.toString(min + RANDOM.nextInt(max - min + 1));
        }
        if (token.startsWith("lastRun:")) {
            String spec = token.substring("lastRun:".length());
            String[] parts = spec.split(":", 2);
            if (parts.length != 2 || !parts[0].matches("\\d+") ||
                !parts[1].matches("(RUN_INPUT_|TEST_SECRET_)[A-Z0-9_]{1,48}")) {
                throw new IllegalArgumentException("lastRun 需要 用例ID:变量名");
            }
            String resolved = lastRunResolver.apply(parts[0] + ":" + parts[1]);
            if (resolved == null || resolved.isBlank()) {
                throw new IllegalArgumentException("找不到上次运行数据：" + spec);
            }
            return resolved;
        }
        throw new IllegalArgumentException("未知测试数据模板：{{" + token + "}}");
    }

    private static int parseNumber(String value, int min, int max) {
        try {
            int number = Integer.parseInt(value.trim());
            if (number < min || number > max) throw new NumberFormatException();
            return number;
        } catch (NumberFormatException error) {
            throw new IllegalArgumentException("模板数字不合法：" + value);
        }
    }

    private static String hex(int length) {
        StringBuilder text = new StringBuilder(length);
        for (int i = 0; i < length; i++) text.append(Character.forDigit(RANDOM.nextInt(16), 16));
        return text.toString().toLowerCase(Locale.ROOT);
    }
}
