package com.sazare.config;

import com.sazare.service.ai.client.AiProviderHttpClient;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 静态文件来自 src/test/resources/static，代替前端打包产物。
@SpringBootTest(properties = "spring.flyway.enabled=false")
@AutoConfigureMockMvc
class WebMvcConfigTest {

    @MockitoBean
    private AiProviderHttpClient aiProviderHttpClient;

    @Autowired
    private MockMvc mockMvc;

    @Test
    void hashedAssetsAreCachedForAYear() throws Exception {
        mockMvc.perform(get("/assets/app-0a1b2c.js"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "max-age=31536000, private, immutable"));
    }

    @Test
    void illustrationsAreCachedForADay() throws Exception {
        mockMvc.perform(get("/illustrations/scene.svg"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "max-age=86400, private"));
    }

    @Test
    void indexPageIsNeverCached() throws Exception {
        mockMvc.perform(get("/index.html"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-cache, no-store, max-age=0, must-revalidate"));
    }
}
