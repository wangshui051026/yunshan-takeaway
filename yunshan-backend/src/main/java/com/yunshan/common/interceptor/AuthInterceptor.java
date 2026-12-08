package com.yunshan.common.interceptor;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yunshan.common.exception.BusinessException;
import com.yunshan.common.result.ErrorCode;
import com.yunshan.common.result.Result;
import com.yunshan.security.Audience;
import com.yunshan.security.JwtTokenProvider;
import io.jsonwebtoken.Claims;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;

/**
 * 三端鉴权：按请求路径前缀判定受众，令牌必须由对应端的密钥签发。
 *
 * <p>学员端令牌拿到 /api/shop 会被这里直接 401（红线：三端账号隔离）。
 */
@Component
public class AuthInterceptor implements HandlerInterceptor {

    public static final String ATTR_USER_ID = "currentUserId";
    public static final String ATTR_AUDIENCE = "currentAudience";
    public static final String ATTR_ROLE = "currentRole";

    private static final String HEADER = "Authorization";
    private static final String PREFIX = "Bearer ";

    private final JwtTokenProvider jwtTokenProvider;
    private final ObjectMapper objectMapper;

    public AuthInterceptor(JwtTokenProvider jwtTokenProvider, ObjectMapper objectMapper) {
        this.jwtTokenProvider = jwtTokenProvider;
        this.objectMapper = objectMapper;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws Exception {
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true;
        }

        Audience expected = resolveAudience(request.getRequestURI());
        if (expected == null) {
            return true;
        }

        String token = extractToken(request);
        if (token == null) {
            writeUnauthorized(response, ErrorCode.UNAUTHORIZED, "请先登录");
            return false;
        }

        try {
            Claims claims = jwtTokenProvider.parse(token, expected);
            request.setAttribute(ATTR_USER_ID, jwtTokenProvider.subjectIdOf(claims));
            request.setAttribute(ATTR_AUDIENCE, expected);
            request.setAttribute(ATTR_ROLE, jwtTokenProvider.roleOf(claims));
            return true;
        } catch (BusinessException e) {
            writeUnauthorized(response, ErrorCode.UNAUTHORIZED, e.getMessage());
            return false;
        }
    }

    private Audience resolveAudience(String uri) {
        if (uri == null) {
            return null;
        }
        if (uri.startsWith("/api/user/")) {
            return Audience.USER;
        }
        if (uri.startsWith("/api/shop/")) {
            return Audience.SHOP;
        }
        if (uri.startsWith("/api/admin/")) {
            return Audience.ADMIN;
        }
        return null;
    }

    private String extractToken(HttpServletRequest request) {
        String header = request.getHeader(HEADER);
        if (header == null || header.trim().isEmpty()) {
            return null;
        }
        String value = header.trim();
        if (value.startsWith(PREFIX)) {
            value = value.substring(PREFIX.length()).trim();
        }
        return value.isEmpty() ? null : value;
    }

    private void writeUnauthorized(HttpServletResponse response, ErrorCode code, String message) throws Exception {
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        Result<Void> body = Result.fail(code, message);
        try (PrintWriter writer = response.getWriter()) {
            writer.write(objectMapper.writeValueAsString(body));
        }
    }
}
