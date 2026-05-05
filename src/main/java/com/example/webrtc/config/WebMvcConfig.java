package com.example.webrtc.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class WebMvcConfig implements WebMvcConfigurer {
    
    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        // 配置 MP4 视频文件访问
        registry.addResourceHandler("/mp4/**")
                .addResourceLocations("classpath:/mp4/")
                .setCachePeriod(0); // 禁用缓存以便开发时调试
    }
}
