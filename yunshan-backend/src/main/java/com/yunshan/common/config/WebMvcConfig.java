package com.yunshan.common.config;

import com.yunshan.common.interceptor.AuthInterceptor;
import com.yunshan.common.interceptor.RequestTimingInterceptor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * 拦截器与跨域配置。登录接口放行，其余 /api/** 一律过鉴权。
 */
@Configuration
public class WebMvcConfig implements WebMvcConfigurer {

    private final AuthInterceptor authInterceptor;
    private final RequestTimingInterceptor requestTimingInterceptor;

    @Value("${yunshan.image.upload-dir:./uploads}")
    private String uploadDir;

    public WebMvcConfig(AuthInterceptor authInterceptor, RequestTimingInterceptor requestTimingInterceptor) {
        this.authInterceptor = authInterceptor;
        this.requestTimingInterceptor = requestTimingInterceptor;
    }

    /**
     * 菜品/套餐图片走本地文件目录（红线：图片本地存储）。
     * 静态资源只读，Spring 自带路径穿越防护。
     */
    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        String location = uploadDir.replace("\\", "/");
        if (!location.endsWith("/")) {
            location = location + "/";
        }
        registry.addResourceHandler("/images/**")
                .addResourceLocations("file:" + location)
                .setCachePeriod(86400);
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        // 计时必须排在鉴权之前：被 401 拦掉的请求也要能算出耗时
        registry.addInterceptor(requestTimingInterceptor)
                .addPathPatterns("/api/**")
                .order(0);

        registry.addInterceptor(authInterceptor)
                .addPathPatterns("/api/user/**", "/api/shop/**", "/api/admin/**")
                .excludePathPatterns(
                        "/api/user/auth/**",
                        "/api/shop/auth/**",
                        "/api/admin/auth/**");
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/api/**")
                .allowedOrigins("http://localhost:8081", "http://127.0.0.1:8081",
                        "http://localhost:8082", "http://127.0.0.1:8082")
                .allowedMethods("GET", "POST", "PUT", "DELETE", "OPTIONS")
                .allowedHeaders("*")
                .allowCredentials(true)
                .maxAge(3600);
    }
}
