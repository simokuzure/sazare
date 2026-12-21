package com.sazare.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.http.CacheControl;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.HandlerTypePredicate;
import org.springframework.web.servlet.config.annotation.PathMatchConfigurer;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.time.Duration;

/**
 * 只给 REST 接口加 /api 前缀，而不是用 context-path，
 * 这样同一个应用还能在根路径托管前端打包产物（云端单容器部署）。
 */
@Configuration
public class WebMvcConfig implements WebMvcConfigurer {

    public static final String API_PREFIX = "/api";

    private static final String STATIC_LOCATION = "classpath:/static/";

    // Vite 产物文件名带内容哈希，内容变了文件名就变，可以长期缓存。
    private static final CacheControl HASHED_ASSET_CACHE =
            CacheControl.maxAge(Duration.ofDays(365)).cachePrivate().immutable();

    // 插画文件名不带哈希，替换后最多一天生效。
    private static final CacheControl IMAGE_CACHE = CacheControl.maxAge(Duration.ofDays(1)).cachePrivate();

    @Override
    public void configurePathMatch(PathMatchConfigurer configurer) {
        configurer.addPathPrefix(API_PREFIX, HandlerTypePredicate
                .forBasePackage("com.sazare.controller")
                .and(HandlerTypePredicate.forAnnotation(RestController.class)));
    }

    /**
     * 未设置 Cache-Control 时，Spring Security 会给所有响应加 no-store，每次打开都要重新下载脚本和插画。
     * index.html 仍走默认处理不缓存：它引用的带哈希文件在新版本部署后就不存在了。
     */
    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        registry.addResourceHandler("/assets/**")
                .addResourceLocations(STATIC_LOCATION + "assets/")
                .setCacheControl(HASHED_ASSET_CACHE);
        registry.addResourceHandler("/illustrations/**")
                .addResourceLocations(STATIC_LOCATION + "illustrations/")
                .setCacheControl(IMAGE_CACHE);
        registry.addResourceHandler("/*.jpg", "/*.svg")
                .addResourceLocations(STATIC_LOCATION)
                .setCacheControl(IMAGE_CACHE);
    }
}
