package com.sazare.config;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AppAccessPropertiesTest {

    private static final String KEY = "k".repeat(AppAccessProperties.MIN_REMEMBER_ME_KEY_LENGTH);
    private static final String PASSWORD = "p".repeat(AppAccessProperties.MIN_PASSWORD_LENGTH);
    private static final Duration VALIDITY = Duration.ofDays(30);

    @Test
    void blankPasswordDisablesProtectionWithoutFurtherChecks() {
        AppAccessProperties properties = new AppAccessProperties("sazare", "", null, null);

        assertThat(properties.enabled()).isFalse();
    }

    @Test
    void validSettingsEnableProtection() {
        assertThat(new AppAccessProperties("sazare", PASSWORD, KEY, VALIDITY).enabled()).isTrue();
    }

    @Test
    void shortPasswordIsRejected() {
        assertThatThrownBy(() -> new AppAccessProperties("sazare", "short", KEY, VALIDITY))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("APP_ACCESS_PASSWORD");
    }

    @Test
    void missingRememberMeKeyIsRejected() {
        assertThatThrownBy(() -> new AppAccessProperties("sazare", PASSWORD, "", VALIDITY))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("APP_REMEMBER_ME_KEY");
    }

    @Test
    void nonPositiveValidityIsRejected() {
        assertThatThrownBy(() -> new AppAccessProperties("sazare", PASSWORD, KEY, Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("APP_REMEMBER_ME_VALIDITY");
    }
}
