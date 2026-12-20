package com.sazare.config;

import com.sazare.service.ai.client.AiProviderHttpClient;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class SecurityConfigTest {

    private static final String USERNAME = "owner";
    private static final String PASSWORD = "correct-horse-battery-staple";
    private static final String REMEMBER_ME_COOKIE = "remember-me";
    private static final String PROTECTED_API = "/api/speech-transcription-config";

    @Nested
    @SpringBootTest(properties = {
            "spring.flyway.enabled=false",
            "app.access.username=" + USERNAME,
            "app.access.password=" + PASSWORD,
            "app.access.remember-me-key=test-remember-me-key-with-32-chars!!",
            "app.access.remember-me-validity=30d"
    })
    @AutoConfigureMockMvc
    class WhenPasswordConfigured {

        @MockitoBean
        private AiProviderHttpClient aiProviderHttpClient;

        @Autowired
        private MockMvc mockMvc;

        @Autowired
        private UserDetailsService userDetailsService;

        @Test
        void apiRequestWithoutLoginReturnsUnifiedJson() throws Exception {
            mockMvc.perform(get(PROTECTED_API))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value(40100))
                    .andExpect(jsonPath("$.data").doesNotExist());
        }

        @Test
        void pageRequestWithoutLoginRedirectsToLoginPage() throws Exception {
            mockMvc.perform(get("/").accept(MediaType.TEXT_HTML))
                    .andExpect(status().isFound())
                    .andExpect(redirectedUrl("/login"));
        }

        @Test
        void healthCheckDoesNotRequireLogin() throws Exception {
            mockMvc.perform(get("/api/health"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(0));
        }

        @Test
        void wrongPasswordIsRejected() throws Exception {
            mockMvc.perform(post("/login").param("username", USERNAME).param("password", "wrong-password"))
                    .andExpect(redirectedUrl("/login?error"));
        }

        @Test
        void rememberMeCookieAloneKeepsTheOwnerLoggedIn() throws Exception {
            Cookie rememberMe = mockMvc.perform(post("/login")
                            .param("username", USERNAME)
                            .param("password", PASSWORD))
                    .andExpect(status().isFound())
                    .andReturn()
                    .getResponse()
                    .getCookie(REMEMBER_ME_COOKIE);

            assertThat(rememberMe).isNotNull();
            assertThat(rememberMe.isHttpOnly()).isTrue();
            assertThat(rememberMe.getMaxAge()).isEqualTo(30 * 24 * 60 * 60);

            // 不带 Session，只带 remember-me Cookie，模拟 Cloud Run 冷启动后的请求。
            mockMvc.perform(get(PROTECTED_API).cookie(rememberMe))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(0));
        }

        @Test
        void loginDoesNotUpgradeStoredPassword() throws Exception {
            mockMvc.perform(post("/login").param("username", USERNAME).param("password", PASSWORD))
                    .andExpect(status().isFound());

            // remember-me 签名包含口令。若登录后被自动升级为 BCrypt（随机盐），
            // 实例重启后口令恢复原值，重启前签发的 Cookie 会全部失效。
            assertThat(userDetailsService.loadUserByUsername(USERNAME).getPassword())
                    .isEqualTo("{noop}" + PASSWORD);
        }

        @Test
        void tamperedRememberMeCookieIsRejected() throws Exception {
            mockMvc.perform(get(PROTECTED_API).cookie(new Cookie(REMEMBER_ME_COOKIE, "b3duZXI6OTk5OTk5OTk5OTk5OTpTSEEyNTY6Zm9yZ2Vk")))
                    .andExpect(status().isUnauthorized());
        }
    }

    @Nested
    @SpringBootTest(properties = "spring.flyway.enabled=false")
    @AutoConfigureMockMvc
    class WhenPasswordNotConfigured {

        @MockitoBean
        private AiProviderHttpClient aiProviderHttpClient;

        @Autowired
        private MockMvc mockMvc;

        @Test
        void everyRequestIsAllowedForLocalDevelopment() throws Exception {
            mockMvc.perform(get(PROTECTED_API))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(0));
        }
    }
}
