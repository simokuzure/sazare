package com.sazare.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * 个人访问保护配置。未设置口令时视为本地开发，不启用登录。
 */
@ConfigurationProperties(prefix = "app.access")
public record AppAccessProperties(
        String username,
        String password,
        String rememberMeKey,
        Duration rememberMeValidity
) {

    // 没有登录失败限流，只能靠口令长度抵御暴力破解。
    static final int MIN_PASSWORD_LENGTH = 16;
    static final int MIN_REMEMBER_ME_KEY_LENGTH = 32;

    public AppAccessProperties {
        // 紧凑构造器不能提前 return，校验放到单独方法里。
        if (!isBlank(password)) {
            validateEnabledSettings(username, password, rememberMeKey, rememberMeValidity);
        }
    }

    public boolean enabled() {
        return !isBlank(password);
    }

    private static void validateEnabledSettings(
            String username, String password, String rememberMeKey, Duration rememberMeValidity) {
        if (isBlank(username)) {
            throw new IllegalArgumentException("启用访问保护时 app.access.username 不能为空");
        }
        if (password.length() < MIN_PASSWORD_LENGTH) {
            throw new IllegalArgumentException("APP_ACCESS_PASSWORD 至少需要 " + MIN_PASSWORD_LENGTH + " 个字符");
        }
        if (isBlank(rememberMeKey) || rememberMeKey.length() < MIN_REMEMBER_ME_KEY_LENGTH) {
            throw new IllegalArgumentException("启用访问保护时 APP_REMEMBER_ME_KEY 至少需要 "
                    + MIN_REMEMBER_ME_KEY_LENGTH + " 个字符");
        }
        if (rememberMeValidity == null || rememberMeValidity.isNegative() || rememberMeValidity.isZero()) {
            throw new IllegalArgumentException("APP_REMEMBER_ME_VALIDITY 必须大于 0");
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
