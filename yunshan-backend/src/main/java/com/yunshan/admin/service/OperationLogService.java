package com.yunshan.admin.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yunshan.admin.entity.Admin;
import com.yunshan.common.interceptor.RequestTimingInterceptor;
import com.yunshan.admin.entity.OperationLog;
import com.yunshan.admin.mapper.AdminMapper;
import com.yunshan.admin.mapper.OperationLogMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import javax.servlet.http.HttpServletRequest;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 操作日志：写与查。
 *
 * <p>三条自我约束：
 * <ol>
 *   <li><b>写日志不允许影响业务</b>：任何异常都吞掉只打 warn —— 日志把下单搞挂是最荒谬的故障；</li>
 *   <li><b>参数必须脱敏</b>：密码类字段直接替换成 ***，其余截断到 500 字，避免把明文密钥写进库；</li>
 *   <li><b>名字存快照</b>：账号改名/删除后，历史日志仍要能读出「当时是谁」。</li>
 * </ol>
 */
@Service
public class OperationLogService {

    private static final Logger log = LoggerFactory.getLogger(OperationLogService.class);

    private static final int PARAM_LIMIT = 500;
    private static final String[] SECRET_KEYS = {"password", "pwd", "token", "oldPassword", "newPassword"};

    private final OperationLogMapper operationLogMapper;
    private final AdminMapper adminMapper;
    private final ObjectMapper objectMapper;

    public OperationLogService(OperationLogMapper operationLogMapper, AdminMapper adminMapper,
                               ObjectMapper objectMapper) {
        this.operationLogMapper = operationLogMapper;
        this.adminMapper = adminMapper;
        this.objectMapper = objectMapper;
    }

    /** 无参数版：登录、查询这类不需要记 body 的动作。 */
    public void record(Long adminId, String module, String operation, boolean success) {
        record(adminId, module, operation, null, success);
    }

    public void record(Long adminId, String module, String operation, Object params, boolean success) {
        try {
            OperationLog entry = new OperationLog();
            entry.setAdminId(adminId == null ? 0L : adminId);
            entry.setAdminName(nameOf(adminId));
            entry.setModule(module);
            entry.setOperation(truncate(operation, 64));
            entry.setParams(serialize(params));
            entry.setResult(success ? 1 : 0);

            HttpServletRequest request = currentRequest();
            if (request != null) {
                entry.setRequestUri(truncate(request.getRequestURI(), 255));
                entry.setIp(clientIp(request));
                entry.setCostMs(elapsedMsOf(request));
            }
            operationLogMapper.insert(entry);
        } catch (Exception e) {
            // 日志失败绝不能冒泡到业务
            log.warn("写操作日志失败 module={} operation={}", module, operation, e);
        }
    }

    public Map<String, Object> page(String module, String keyword, Integer page, Integer size) {
        int current = page == null || page < 1 ? 1 : page;
        int pageSize = size == null || size < 1 ? 20 : Math.min(size, 100);
        String kw = keyword == null || keyword.trim().isEmpty() ? null : keyword.trim();

        List<OperationLog> list = operationLogMapper.page(module, kw, (current - 1) * pageSize, pageSize);
        long total = operationLogMapper.count(module, kw);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("list", list);
        result.put("total", total);
        result.put("page", current);
        result.put("size", pageSize);
        result.put("pages", pageSize == 0 ? 0 : (total + pageSize - 1) / pageSize);
        return result;
    }

    public long lastDayCount() {
        return operationLogMapper.countLastDay();
    }

    private String nameOf(Long adminId) {
        if (adminId == null) {
            return "系统";
        }
        Admin admin = adminMapper.selectById(adminId);
        return admin == null ? "未知账号(" + adminId + ")" : admin.getName();
    }

    private String serialize(Object params) {
        if (params == null) {
            return null;
        }
        try {
            Map<String, Object> safe = new LinkedHashMap<>();
            if (params instanceof Map) {
                ((Map<?, ?>) params).forEach((k, v) -> {
                    String key = String.valueOf(k);
                    safe.put(key, isSecret(key) ? "***" : v);
                });
            } else {
                // 非 Map 入参（如 DTO 对象）先转 Map 再脱敏，避免密码字段落库
                Map<?, ?> raw = objectMapper.convertValue(params, Map.class);
                raw.forEach((k, v) -> {
                    String key = String.valueOf(k);
                    safe.put(key, isSecret(key) ? "***" : v);
                });
            }
            return truncate(objectMapper.writeValueAsString(safe), PARAM_LIMIT);
        } catch (Exception e) {
            return truncate(String.valueOf(params), PARAM_LIMIT);
        }
    }

    private boolean isSecret(String key) {
        String lower = key.toLowerCase();
        for (String secret : SECRET_KEYS) {
            if (lower.contains(secret.toLowerCase())) {
                return true;
            }
        }
        return false;
    }

    private String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max) + "…";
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

    /** 从请求开始到现在（写日志这一刻）的耗时，代表业务处理时间。 */
    private Integer elapsedMsOf(HttpServletRequest request) {
        Object start = request.getAttribute(RequestTimingInterceptor.ATTR_START);
        if (!(start instanceof Long)) {
            return null;
        }
        long cost = System.currentTimeMillis() - (Long) start;
        return cost > 60000 ? 60000 : (int) cost;
    }

    /** 反向代理后 X-Forwarded-For 才是真实来源；没有就用直连地址。 */
    private String clientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.trim().isEmpty()) {
            return truncate(forwarded.split(",")[0].trim(), 64);
        }
        return truncate(request.getRemoteAddr(), 64);
    }
}
