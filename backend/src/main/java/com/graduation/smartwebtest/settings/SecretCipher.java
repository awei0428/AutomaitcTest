package com.graduation.smartwebtest.settings;

import com.graduation.smartwebtest.api.ApiException;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/** 使用本机配置密钥加密需要回显给服务器的凭据（模型 API Key、SMTP 密码）。 */
@Component
public class SecretCipher {
    private final byte[] encryptionKey;

    public SecretCipher(@Value("${app.settings.encryption-key:}") String key) {
        this.encryptionKey = key.isBlank() ? null : Base64.getDecoder().decode(key);
        if (encryptionKey != null && encryptionKey.length != 32)
            throw new IllegalArgumentException("APP_SETTINGS_KEY 必须是 32 字节 Base64");
    }

    public String encrypt(String plaintext) {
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
        } catch (Exception error) { throw new IllegalStateException("凭据加密失败", error); }
    }

    public String decrypt(String ciphertext) {
        if (ciphertext == null || ciphertext.isBlank()) return "";
        if (encryptionKey == null) throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
            "SETTINGS_KEY_MISSING", "服务器缺少设置加密密钥");
        try {
            byte[] packed = Base64.getDecoder().decode(ciphertext);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(encryptionKey, "AES"),
                new GCMParameterSpec(128, Arrays.copyOfRange(packed, 0, 12)));
            return new String(cipher.doFinal(Arrays.copyOfRange(packed, 12, packed.length)),
                StandardCharsets.UTF_8);
        } catch (Exception error) { throw new IllegalStateException("凭据解密失败", error); }
    }
}
