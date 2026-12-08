package com.yunshan.common.aspect;

import com.yunshan.admin.entity.OperationLog;
import com.yunshan.admin.service.OperationLogService;
import com.yunshan.common.interceptor.AuthInterceptor;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Pointcut;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import javax.servlet.http.HttpServletRequest;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 商家侧写操作审计（W6）。
 *
 * <p>为什么用切面而不是在每个 Controller 里手写一行 log：
 * 手写会漏 —— 新增接口时十个人有九个想不起来。切面按「HTTP 方法 + 路径」判定，
 * 只要以后有人加了 POST/PUT/DELETE，自动就进日志。
 *
 * <p>只拦 {@code com.yunshan.shop.controller} 下的写方法。登录接口（POST /auth/login）
 * 除外：那时候还没有 employee 身份，而且失败登录记到商家日志里意义不大（没有可追的操作人）。
 *
 * <p><b>日志绝不影响业务</b>：环绕通知里如果业务抛异常，原样往上抛；
 * 写日志的异常在 OperationLogService 内部被吞掉，这里再加一层兜底。
 */
@Aspect
@Component
@Order(10)
public class ShopAuditAspect {

    private static final Logger log = LoggerFactory.getLogger(ShopAuditAspect.class);

    private final OperationLogService operationLogService;

    public ShopAuditAspect(OperationLogService operationLogService) {
        this.operationLogService = operationLogService;
    }

    /** 商家控制器的所有公开方法。 */
    @Pointcut("execution(public * com.yunshan.shop.controller..*(..))")
    void shopControllers() {
    }

    @Around("shopControllers()")
    public Object audit(ProceedingJoinPoint joinPoint) throws Throwable {
        String method = httpMethod();
        if (!isWrite(method)) {
            return joinPoint.proceed();
        }

        String uri = requestUri();
        if (uri != null && uri.contains("/api/shop/auth/")) {
            // 登录没有身份可记，跳过
            return joinPoint.proceed();
        }

        String module = moduleOf(uri);
        String operation = operationOf(method, uri);
        boolean success = false;
        try {
            Object result = joinPoint.proceed();
            success = true;
            return result;
        } finally {
            try {
                Long employeeId = currentShopId();
                Map<String, Object> params = paramsOf(joinPoint);
                operationLogService.recordShop(employeeId, module, operation, params, success);
            } catch (Exception e) {
                // 双保险：日志的任何问题都不能改变业务结果
                log.warn("商家审计切面写日志失败 uri={}", uri, e);
            }
        }
    }

    private boolean isWrite(String method) {
        return "POST".equals(method) || "PUT".equals(method)
                || "DELETE".equals(method) || "PATCH".equals(method);
    }

    /**
     * 路径第二段当模块：/api/shop/dish/1 → dish。
     *
     * <p>这里刻意用英文路径段而不是中文名：模块值来自 URL，前端筛选也直接用它，
     * 少一层「dish ↔ 菜品」的映射表要维护。
     */
    private String moduleOf(String uri) {
        if (uri == null) {
            return "shop";
        }
        String trimmed = uri.startsWith("/") ? uri.substring(1) : uri;
        String[] parts = trimmed.split("/");
        // parts = [api, shop, dish, ...]
        if (parts.length >= 3) {
            return parts[2];
        }
        return "shop";
    }

    /** 动作描述：METHOD /api/shop/dish/1/status → 「POST /shop/dish/1/status」。 */
    private String operationOf(String method, String uri) {
        String path = uri == null ? "" : uri;
        int idx = path.indexOf("/api/shop");
        if (idx >= 0) {
            path = path.substring(idx + "/api".length());
        }
        return method + " " + path;
    }

    /**
     * 记录方法参数，跳过 Servlet 对象（序列化会炸）。
     *
     * <p>DTO 与 Map 都按 arg0 / arg1 的键存进去，具体字段脱敏交给 OperationLogService
     * 的 Jackson 转换统一处理 —— 这里只负责「别把不可序列化的东西塞进去」。
     */
    private Map<String, Object> paramsOf(ProceedingJoinPoint joinPoint) {
        Map<String, Object> params = new LinkedHashMap<>();
        Object[] args = joinPoint.getArgs();
        if (args != null) {
            for (int i = 0; i < args.length; i++) {
                Object arg = args[i];
                if (isInfrastructure(arg)) {
                    continue;
                }
                params.put("arg" + i, arg);
            }
        }
        return params.isEmpty() ? null : params;
    }

    /** 这些对象不能序列化进日志（会抛异常或泄密）。 */
    private boolean isInfrastructure(Object value) {
        if (value == null) {
            return true;
        }
        return value instanceof javax.servlet.ServletRequest
                || value instanceof javax.servlet.http.HttpServletResponse
                || value instanceof java.io.InputStream
                || value instanceof org.springframework.web.multipart.MultipartFile;
    }

    private Long currentShopId() {
        try {
            ServletRequestAttributes attrs =
                    (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
            if (attrs == null) {
                return null;
            }
            Object id = attrs.getRequest().getAttribute(AuthInterceptor.ATTR_USER_ID);
            return id instanceof Number ? ((Number) id).longValue() : null;
        } catch (Exception e) {
            return null;
        }
    }

    private String httpMethod() {
        HttpServletRequest request = currentRequest();
        return request == null ? null : request.getMethod();
    }

    private String requestUri() {
        HttpServletRequest request = currentRequest();
        return request == null ? null : request.getRequestURI();
    }

    private HttpServletRequest currentRequest() {
        try {
            ServletRequestAttributes attrs =
                    (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
            return attrs == null ? null : attrs.getRequest();
        } catch (Exception e) {
            return null;
        }
    }
}
