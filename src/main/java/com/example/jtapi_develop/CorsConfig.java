package com.example.jtapi_develop;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.filter.CorsFilter;
import org.springframework.web.cors.reactive.CorsWebFilter;
import jakarta.servlet.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;

@Configuration
public class CorsConfig implements WebMvcConfigurer {

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        // 統一的 CORS 配置 - 支援同事的跨域連線
        registry.addMapping("/**")
                .allowedOriginPatterns(
                    "http://localhost:8080",
                    "http://127.0.0.1:8080",
                    "http://192.168.*:8080",
                    "https://localhost:8080",
                    "https://127.0.0.1:8080",
                    "https://192.168.12.129:8080",
                    // 同時支援沒有端口號的版本
                    "http://localhost",
                    "http://127.0.0.1",
                    "http://192.168.*",
                    "https://localhost",
                    "https://127.0.0.1",
                    "https://192.168.12.129"
                )
                .allowedMethods("GET", "POST", "PUT", "DELETE", "OPTIONS", "HEAD", "PATCH")
                .allowedHeaders("*")
                .exposedHeaders("*")
                .allowCredentials(false)
                .maxAge(86400);
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        // 為 JavaScript 檔案設定無快取標頭，確保總是載入最新版本
        registry.addResourceHandler("/avaya-phone-web-component-v2.js")
                .addResourceLocations("classpath:/static/")
                .setCacheControl(org.springframework.http.CacheControl.noCache().mustRevalidate());
        // 其他靜態資源保持預設快取行為
        registry.addResourceHandler("/**")
                .addResourceLocations("classpath:/static/");
    }

    @Bean
    public Filter corsLoggingFilter() {
        return new Filter() {
            @Override
            public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
                    throws IOException, ServletException {
                HttpServletRequest httpRequest = (HttpServletRequest) request;
                HttpServletResponse httpResponse = (HttpServletResponse) response;
                String origin = httpRequest.getHeader("Origin");
                String method = httpRequest.getMethod();
                String uri = httpRequest.getRequestURI();
                // 記錄 CORS 相關請求
                if (origin != null || "OPTIONS".equals(method)) {
                    System.out.println("🌐 CORS Request - Origin: " + origin +
                                     ", Method: " + method +
                                     ", URI: " + uri +
                                     ", Remote: " + httpRequest.getRemoteAddr());
                }
                chain.doFilter(request, response);
                // 記錄回應標頭
                if (origin != null || "OPTIONS".equals(method)) {
                    String allowOrigin = httpResponse.getHeader("Access-Control-Allow-Origin");
                    String allowMethods = httpResponse.getHeader("Access-Control-Allow-Methods");
                    System.out.println("🌐 CORS Response - Allow-Origin: " + allowOrigin +
                                     ", Allow-Methods: " + allowMethods +
                                     ", Status: " + httpResponse.getStatus());
                }
            }
        };
    }
}