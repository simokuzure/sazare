package com.sazare.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.HandlerTypePredicate;
import org.springframework.web.servlet.config.annotation.PathMatchConfigurer;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * 只给 REST 接口加 /api 前缀，而不是用 context-path，
 * 这样同一个应用还能在根路径托管前端打包产物（云端单容器部署）。
 */
@Configuration
public class WebMvcConfig implements WebMvcConfigurer {

    public static final String API_PREFIX = "/api";

    @Override
    public void configurePathMatch(PathMatchConfigurer configurer) {
        configurer.addPathPrefix(API_PREFIX, HandlerTypePredicate
                .forBasePackage("com.sazare.controller")
                .and(HandlerTypePredicate.forAnnotation(RestController.class)));
    }
}
