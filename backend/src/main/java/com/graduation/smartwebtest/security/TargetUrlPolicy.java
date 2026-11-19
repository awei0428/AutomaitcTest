package com.graduation.smartwebtest.security;

import com.graduation.smartwebtest.api.ApiException;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;
import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
public class TargetUrlPolicy {
    private final Set<String> allowedOrigins;
    private final JdbcTemplate jdbc;

    public TargetUrlPolicy(@Value("${app.targets.allowed-origins}") String configuredOrigins) {
        this(configuredOrigins, null);
    }

    @Autowired
    public TargetUrlPolicy(@Value("${app.targets.allowed-origins}") String configuredOrigins,
                           JdbcTemplate jdbc) {
        this.jdbc = jdbc;
        this.allowedOrigins = Arrays.stream(configuredOrigins.split(","))
            .map(String::trim)
            .filter(value -> !value.isEmpty())
            .map(value -> parseOrigin(value, true))
            .collect(Collectors.toUnmodifiableSet());
        if (allowedOrigins.isEmpty()) {
            throw new IllegalArgumentException("至少配置一个允许的目标站点");
        }
    }

    public String validateBaseUrl(String rawUrl) {
        String origin = parseOrigin(rawUrl, false);
        if (!allowedOrigins.contains(origin) && (jdbc == null || jdbc.queryForObject(
            "SELECT COUNT(*) FROM target_allowlist WHERE origin=?", Long.class, origin) == 0)) {
            throw forbidden();
        }
        URI uri = URI.create(origin);
        String host = uri.getHost();
        boolean local = host.equals("localhost") || host.equals("127.0.0.1");
        if (local) {
            validateLocalHost(host);
        } else {
            if (!uri.getScheme().equals("https")) {
                throw forbidden();
            }
            validatePublicHost(host);
        }
        return origin;
    }

    public record AllowedTarget(String origin, boolean builtIn) {}

    public java.util.List<AllowedTarget> list() {
        java.util.List<AllowedTarget> result = new java.util.ArrayList<>();
        allowedOrigins.stream().sorted().forEach(value -> result.add(new AllowedTarget(value, true)));
        if (jdbc != null) result.addAll(jdbc.query("SELECT origin FROM target_allowlist ORDER BY origin",
            (rs, n) -> new AllowedTarget(rs.getString(1), false)));
        return result;
    }

    public AllowedTarget add(String rawUrl) {
        String origin = parseOrigin(rawUrl, false);
        URI uri = URI.create(origin);
        if (!uri.getScheme().equals("https") || uri.getHost().equals("localhost") ||
            uri.getHost().equals("127.0.0.1")) throw forbidden();
        validatePublicHost(uri.getHost());
        if (!allowedOrigins.contains(origin)) jdbc.update(
            "INSERT IGNORE INTO target_allowlist(origin,created_at) VALUES (?,UTC_TIMESTAMP(3))", origin);
        return new AllowedTarget(origin, allowedOrigins.contains(origin));
    }

    public void remove(String rawUrl) {
        String origin = parseOrigin(rawUrl, false);
        if (allowedOrigins.contains(origin)) throw new ApiException(HttpStatus.CONFLICT,
            "TARGET_BUILT_IN", "内置站点由服务器配置管理");
        jdbc.update("DELETE FROM target_allowlist WHERE origin=?", origin);
    }

    public String validatePagePath(String baseUrl, String pagePath) {
        String origin = validateBaseUrl(baseUrl);
        if (pagePath == null || pagePath.isBlank() || pagePath.length() > 512 ||
            !pagePath.startsWith("/") || pagePath.contains("//") || pagePath.contains("..") ||
            Arrays.stream(pagePath.split("/")).anyMatch(segment -> segment.equals(".")) ||
            !pagePath.matches("/[A-Za-z0-9/_\\-.]*")) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "页面路径不合法");
        }
        return origin + pagePath;
    }

    public void validateRequestUrl(String requestUrl, String projectBaseUrl) {
        try {
            if (requestUrl == null || requestUrl.length() > 2048 || requestUrl.indexOf('\\') >= 0) {
                throw forbidden();
            }
            URI uri = new URI(requestUrl);
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
            if ((!scheme.equals("http") && !scheme.equals("https")) || host.isBlank() ||
                uri.getRawUserInfo() != null) throw forbidden();
            int port = uri.getPort();
            if (port == -1) port = scheme.equals("https") ? 443 : 80;
            String formattedHost = host.contains(":") ? "[" + host + "]" : host;
            String origin = scheme + "://" + formattedHost + ":" + port;
            if (!origin.equals(validateBaseUrl(projectBaseUrl))) throw forbidden();
        } catch (URISyntaxException exception) {
            throw forbidden();
        }
    }

    private static String parseOrigin(String rawUrl, boolean configuration) {
        if (rawUrl == null || rawUrl.isBlank() || rawUrl.length() > 512 ||
            rawUrl.chars().anyMatch(ch -> Character.isWhitespace(ch) || Character.isISOControl(ch) || ch == '\\')) {
            throw invalid(configuration);
        }
        try {
            URI uri = new URI(rawUrl);
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
            String path = uri.getRawPath();
            if ((!scheme.equals("http") && !scheme.equals("https")) || host.isBlank() ||
                host.endsWith(".") || uri.getRawUserInfo() != null || uri.getRawQuery() != null ||
                uri.getRawFragment() != null || (path != null && !path.isEmpty() && !path.equals("/"))) {
                throw invalid(configuration);
            }
            int port = uri.getPort();
            if (port == -1) port = scheme.equals("https") ? 443 : 80;
            if (port < 1 || port > 65535) throw invalid(configuration);
            String formattedHost = host.contains(":") ? "[" + host + "]" : host;
            return scheme + "://" + formattedHost + ":" + port;
        } catch (URISyntaxException exception) {
            throw invalid(configuration);
        }
    }

    private static void validateLocalHost(String host) {
        try {
            for (InetAddress address : InetAddress.getAllByName(host)) {
                if (!address.isLoopbackAddress()) throw forbidden();
            }
        } catch (UnknownHostException exception) {
            throw forbidden();
        }
    }

    private static void validatePublicHost(String host) {
        try {
            InetAddress[] addresses = InetAddress.getAllByName(host);
            if (addresses.length == 0) throw forbidden();
            for (InetAddress address : addresses) {
                if (isForbiddenAddress(address)) throw forbidden();
            }
        } catch (UnknownHostException exception) {
            throw forbidden();
        }
    }

    private static boolean isForbiddenAddress(InetAddress address) {
        if (address.isAnyLocalAddress() || address.isLoopbackAddress() ||
            address.isLinkLocalAddress() || address.isSiteLocalAddress() ||
            address.isMulticastAddress()) return true;
        if (address instanceof Inet4Address) {
            byte[] bytes = address.getAddress();
            int a = bytes[0] & 255;
            int b = bytes[1] & 255;
            int c = bytes[2] & 255;
            return a == 0 || a == 10 || a == 127 || a >= 224 ||
                (a == 100 && b >= 64 && b <= 127) ||
                (a == 169 && b == 254) || (a == 172 && b >= 16 && b <= 31) ||
                (a == 192 && (b == 0 || (b == 168))) ||
                (a == 198 && (b == 18 || b == 19 || (b == 51 && c == 100))) ||
                (a == 203 && b == 0 && c == 113);
        }
        if (address instanceof Inet6Address) {
            byte[] bytes = address.getAddress();
            int first = bytes[0] & 255;
            return (first & 0xfe) == 0xfc ||
                (first == 0x20 && (bytes[1] & 255) == 0x01 && (bytes[2] & 255) == 0x0d && (bytes[3] & 255) == 0xb8);
        }
        return true;
    }

    private static RuntimeException invalid(boolean configuration) {
        if (configuration) return new IllegalArgumentException("目标站点白名单配置不合法");
        return new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "目标 URL 必须是站点根地址，且不能包含凭证、查询或片段");
    }

    private static ApiException forbidden() {
        return new ApiException(HttpStatus.FORBIDDEN, "TARGET_URL_FORBIDDEN", "目标 URL 不在允许范围内");
    }
}
