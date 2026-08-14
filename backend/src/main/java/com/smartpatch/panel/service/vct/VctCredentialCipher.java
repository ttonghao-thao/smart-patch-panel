package com.smartpatch.panel.service.vct;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

@Component
public class VctCredentialCipher {

    private static final String PREFIX = "v1:";
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;
    private final byte[] key;
    private final SecureRandom secureRandom = new SecureRandom();

    public VctCredentialCipher(@Value("${app.nms.vct.credential-key:}") String encodedKey) {
        this.key = decodeKey(encodedKey);
    }

    public boolean isConfigured() {
        return key != null;
    }

    public String encrypt(String plaintext) {
        requireConfigured();
        if (!StringUtils.hasText(plaintext)) {
            throw new IllegalArgumentException("SSH 密码不能为空");
        }
        try {
            byte[] iv = new byte[IV_BYTES];
            secureRandom.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(TAG_BITS, iv));
            byte[] encrypted = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            ByteBuffer payload = ByteBuffer.allocate(iv.length + encrypted.length).put(iv).put(encrypted);
            return PREFIX + Base64.getEncoder().encodeToString(payload.array());
        } catch (GeneralSecurityException error) {
            throw new IllegalStateException("VCT SSH 密码加密失败", error);
        }
    }

    public String decrypt(String encryptedValue) {
        requireConfigured();
        if (!StringUtils.hasText(encryptedValue) || !encryptedValue.startsWith(PREFIX)) {
            throw new IllegalStateException("VCT SSH 密码密文格式无效");
        }
        try {
            byte[] payload = Base64.getDecoder().decode(encryptedValue.substring(PREFIX.length()));
            if (payload.length <= IV_BYTES) {
                throw new IllegalStateException("VCT SSH 密码密文格式无效");
            }
            byte[] iv = java.util.Arrays.copyOfRange(payload, 0, IV_BYTES);
            byte[] encrypted = java.util.Arrays.copyOfRange(payload, IV_BYTES, payload.length);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(TAG_BITS, iv));
            return new String(cipher.doFinal(encrypted), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException error) {
            throw new IllegalStateException("VCT SSH 密码解密失败，请检查 APP_NMS_VCT_CREDENTIAL_KEY", error);
        }
    }

    private void requireConfigured() {
        if (!isConfigured()) {
            throw new IllegalStateException("未配置 APP_NMS_VCT_CREDENTIAL_KEY，无法保存或使用 VCT SSH 凭据");
        }
    }

    private byte[] decodeKey(String encodedKey) {
        if (!StringUtils.hasText(encodedKey)) {
            return null;
        }
        try {
            byte[] decoded = Base64.getDecoder().decode(encodedKey.trim());
            if (decoded.length != 32) {
                throw new IllegalArgumentException("APP_NMS_VCT_CREDENTIAL_KEY 必须是 Base64 编码的 32 字节密钥");
            }
            return decoded;
        } catch (IllegalArgumentException error) {
            throw new IllegalStateException("APP_NMS_VCT_CREDENTIAL_KEY 配置无效", error);
        }
    }
}
