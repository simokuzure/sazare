package com.sazare.config;

import com.sazare.common.ApiResponse;
import com.sazare.exception.ErrorCode;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.server.servlet.CookieSameSiteSupplier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;

/**
 * 个人口令登录：表单登录 + remember-me 签名 Cookie。
 * Cloud Run 缩容后内存 Session 会丢失，remember-me Cookie 不依赖服务端状态，冷启动后依然有效。
 */
@Configuration
@EnableConfigurationProperties(AppAccessProperties.class)
public class SecurityConfig {

    private static final String OWNER_ROLE = "OWNER";
    private static final String API_PATTERN = WebMvcConfig.API_PREFIX + "/**";
    private static final String HEALTH_PATH = WebMvcConfig.API_PREFIX + "/health";

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            AppAccessProperties properties,
            UserDetailsService userDetailsService,
            ObjectMapper objectMapper
    ) throws Exception {
        // 所有 Cookie 都是 SameSite=Lax（见 cookieSameSiteSupplier），跨站请求不会携带登录态，
        // 因此关闭 CSRF Token，避免前端每个请求都要额外携带 Token。
        http.csrf(AbstractHttpConfigurer::disable);
        if (!properties.enabled()) {
            return http.authorizeHttpRequests(requests -> requests.anyRequest().permitAll()).build();
        }

        return http
                .authorizeHttpRequests(requests -> requests
                        .requestMatchers(HttpMethod.GET, HEALTH_PATH).permitAll()
                        .anyRequest().authenticated())
                .formLogin(form -> form.permitAll())
                .rememberMe(rememberMe -> rememberMe
                        .key(properties.rememberMeKey())
                        .tokenValiditySeconds(Math.toIntExact(properties.rememberMeValidity().toSeconds()))
                        .alwaysRemember(true)
                        .userDetailsService(userDetailsService))
                .exceptionHandling(exceptions -> exceptions.defaultAuthenticationEntryPointFor(
                        apiAuthenticationEntryPoint(objectMapper),
                        PathPatternRequestMatcher.pathPattern(API_PATTERN)))
                .build();
    }

    @Bean
    public UserDetailsService userDetailsService(AppAccessProperties properties) {
        if (!properties.enabled()) {
            return new InMemoryUserDetailsManager();
        }
        // remember-me 签名包含 UserDetails#getPassword()，口令必须在每次启动后保持一致：
        // 1. 用 {noop} 保存。BCrypt 每次启动盐值不同；口令本就来自明文环境变量。
        // 2. 只暴露查询方法。InMemoryUserDetailsManager 同时实现 UserDetailsPasswordService，
        //    登录成功后会被自动升级为 BCrypt，签发的 Cookie 在实例重启后就会失效。
        InMemoryUserDetailsManager owner = new InMemoryUserDetailsManager(User.withUsername(properties.username())
                .password("{noop}" + properties.password())
                .roles(OWNER_ROLE)
                .build());
        return owner::loadUserByUsername;
    }

    @Bean
    public CookieSameSiteSupplier cookieSameSiteSupplier() {
        return CookieSameSiteSupplier.ofLax();
    }

    /**
     * 接口请求未登录时返回统一 JSON，而不是跳转到登录页。
     */
    private AuthenticationEntryPoint apiAuthenticationEntryPoint(ObjectMapper objectMapper) {
        return (request, response, exception) -> {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            objectMapper.writeValue(response.getWriter(), ApiResponse.error(
                    ErrorCode.UNAUTHORIZED.getCode(), ErrorCode.UNAUTHORIZED.getMessage()));
        };
    }
}
