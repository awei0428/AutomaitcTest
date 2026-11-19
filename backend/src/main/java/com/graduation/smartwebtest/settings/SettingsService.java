package com.graduation.smartwebtest.settings;

import com.graduation.smartwebtest.api.ApiException;
import com.graduation.smartwebtest.auth.AuthContext;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.Set;
import java.util.stream.Collectors;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class SettingsService {
    private final JdbcTemplate jdbc;
    private final String envBase;
    private final String envModel;
    private final String envKey;
    private final byte[] encryptionKey;
    private final Set<String> allowedAiHosts;
    private final String allowedTargets;

    public SettingsService(JdbcTemplate jdbc,
        @Value("${app.ai.base-url:}") String envBase,
        @Value("${app.ai.model:}") String envModel,
        @Value("${app.ai.api-key:}") String envKey,
        @Value("${app.settings.encryption-key:}") String key,
        @Value("${app.ai.allowed-hosts:api.openai.com,localhost,127.0.0.1}") String hosts,
        @Value("${app.targets.allowed-origins}") String allowedTargets) {
        this.jdbc = jdbc;
        this.envBase = envBase.trim();
        this.envModel = envModel.trim();
        this.envKey = envKey.trim();
        this.encryptionKey = key.isBlank() ? null : Base64.getDecoder().decode(key);
        if (encryptionKey != null && encryptionKey.length != 32)
            throw new IllegalArgumentException("APP_SETTINGS_KEY 必须是 32 字节 Base64");
        this.allowedAiHosts = Arrays.stream(hosts.split(",")).map(String::trim)
            .filter(s -> !s.isEmpty()).collect(Collectors.toUnmodifiableSet());
        this.allowedTargets = allowedTargets;
    }

    public record SettingsView(String aiBaseUrl, String aiModel, boolean apiKeyConfigured,
        boolean visionEnabled, int maxCases, boolean autoAiReport, String reportTitle,
        String allowedTargets, String allowedAiHosts, String browser, int runConcurrency,
        int scanConcurrency, int defaultTimeoutMs) {}
    public record SettingsUpdate(String aiBaseUrl, String aiModel, String apiKey,
        boolean clearApiKey, boolean visionEnabled, int maxCases, boolean autoAiReport,
        String reportTitle) {}
    public record AiConfig(String baseUrl, String model, String apiKey, boolean visionEnabled,
        boolean autoAiReport, int maxCases, String reportTitle) {
        public boolean configured() {
            return !baseUrl.isBlank() && !model.isBlank() && !apiKey.isBlank();
        }
    }

    private record Stored(String base, String model, String cipher, boolean vision,
        int maxCases, boolean autoReport, String title) {}

    private Stored stored() {
        return jdbc.queryForObject("SELECT * FROM workspace_settings WHERE workspace_id = ?", (rs, n) ->
            new Stored(rs.getString("ai_base_url"), rs.getString("ai_model"),
                rs.getString("ai_key_cipher"), rs.getBoolean("vision_enabled"),
                rs.getInt("max_cases"), rs.getBoolean("auto_ai_report"),
                rs.getString("report_title")), AuthContext.current().workspaceId());
    }

    public AiConfig config() {
        Stored row = stored();
        return new AiConfig(row.base().isBlank() ? envBase : row.base(),
            row.model().isBlank() ? envModel : row.model(),
            row.cipher() == null ? (row.base().isBlank() || row.base().equals(envBase) ? envKey : "") : decrypt(row.cipher()),
            row.vision(), row.autoReport(), row.maxCases(), row.title());
    }

    public SettingsView view() {
        AiConfig ai = config();
        return new SettingsView(ai.baseUrl(), ai.model(), !ai.apiKey().isBlank(),
            ai.visionEnabled(), ai.maxCases(), ai.autoAiReport(), ai.reportTitle(),
            allowedTargets, String.join(", ", allowedAiHosts), "Chromium", 2, 2, 5000);
    }

    public SettingsView update(SettingsUpdate input) {
        String base = input.aiBaseUrl() == null ? "" : input.aiBaseUrl().trim();
        String model = input.aiModel() == null ? "" : input.aiModel().trim();
        String title = input.reportTitle() == null ? "" : input.reportTitle().trim();
        if (base.length() > 500 || model.length() > 150 || title.isBlank() ||
            title.length() > 150 || input.maxCases() < 1 || input.maxCases() > 3)
            invalid("设置参数超出范围");
        if (!base.isBlank()) endpoint(base);
        if (input.apiKey() != null && input.apiKey().length() > 1000) invalid("API Key 过长");
        Stored old = stored();
        String cipher = old.cipher();
        String previousBase = old.base().isBlank() ? envBase : old.base();
        String nextBase = base.isBlank() ? envBase : base;
        if (!nextBase.equals(previousBase) && !input.clearApiKey() &&
            (input.apiKey() == null || input.apiKey().isBlank()) &&
            (cipher != null || !envKey.isBlank()))
            invalid("更换接口基址时，请填写新接口的 API Key");
        if (input.clearApiKey()) cipher = null;
        else if (input.apiKey() != null && !input.apiKey().isBlank())
            cipher = encrypt(input.apiKey().trim());
        jdbc.update("UPDATE workspace_settings SET ai_base_url=?, ai_model=?, ai_key_cipher=?, " +
            "vision_enabled=?, max_cases=?, auto_ai_report=?, report_title=?, " +
            "updated_at=UTC_TIMESTAMP(3) WHERE workspace_id=?",
            base, model, cipher, input.visionEnabled(), input.maxCases(),
            input.autoAiReport(), title, AuthContext.current().workspaceId());
        return view();
    }

    public URI endpoint(String baseUrl) {
        try {
            URI uri = URI.create(baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length()-1) : baseUrl);
            String host = uri.getHost();
            boolean local = "localhost".equalsIgnoreCase(host) || "127.0.0.1".equals(host);
            if (host == null || !allowedAiHosts.contains(host) || uri.getUserInfo() != null ||
                uri.getQuery() != null || uri.getFragment() != null ||
                !(uri.getScheme().equals("https") || (local && uri.getScheme().equals("http"))))
                throw new IllegalArgumentException();
            return URI.create(uri.toString() + "/chat/completions");
        } catch (RuntimeException error) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "AI_CONFIG_INVALID",
                "模型接口地址不合法或不在 AI 域名白名单");
        }
    }

    private String encrypt(String plaintext) {
        if (encryptionKey == null) throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
            "SETTINGS_KEY_MISSING", "服务器尚未配置设置加密密钥");
        try {
            byte[] iv = new byte[12];
            new SecureRandom().nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(encryptionKey, "AES"),
                new GCMParameterSpec(128, iv));
            byte[] body = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            byte[] packed = new byte[iv.length + body.length];
            System.arraycopy(iv, 0, packed, 0, iv.length);
            System.arraycopy(body, 0, packed, iv.length, body.length);
            return Base64.getEncoder().encodeToString(packed);
        } catch (Exception error) { throw new IllegalStateException("API Key 加密失败", error); }
    }

    private String decrypt(String ciphertext) {
        if (encryptionKey == null) throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
            "SETTINGS_KEY_MISSING", "服务器缺少设置加密密钥");
        try {
            byte[] packed = Base64.getDecoder().decode(ciphertext);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(encryptionKey, "AES"),
                new GCMParameterSpec(128, Arrays.copyOfRange(packed, 0, 12)));
            return new String(cipher.doFinal(Arrays.copyOfRange(packed, 12, packed.length)),
                StandardCharsets.UTF_8);
        } catch (Exception error) { throw new IllegalStateException("API Key 解密失败", error); }
    }

    private static void invalid(String message) {
        throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", message);
    }
}
