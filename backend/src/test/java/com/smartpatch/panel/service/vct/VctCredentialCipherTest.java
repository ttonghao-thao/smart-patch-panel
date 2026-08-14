package com.smartpatch.panel.service.vct;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Base64;
import org.junit.jupiter.api.Test;

class VctCredentialCipherTest {

    @Test
    void encryptsWithRandomizedAesGcmAndDecrypts() {
        String key = Base64.getEncoder().encodeToString(new byte[32]);
        VctCredentialCipher cipher = new VctCredentialCipher(key);

        String first = cipher.encrypt("switch-password");
        String second = cipher.encrypt("switch-password");

        assertThat(first).startsWith("v1:").isNotEqualTo(second);
        assertThat(cipher.decrypt(first)).isEqualTo("switch-password");
        assertThat(cipher.decrypt(second)).isEqualTo("switch-password");
    }

    @Test
    void refusesCredentialOperationsWithoutConfiguredKey() {
        VctCredentialCipher cipher = new VctCredentialCipher("");

        assertThat(cipher.isConfigured()).isFalse();
        assertThatThrownBy(() -> cipher.encrypt("secret"))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("APP_NMS_VCT_CREDENTIAL_KEY");
    }
}
