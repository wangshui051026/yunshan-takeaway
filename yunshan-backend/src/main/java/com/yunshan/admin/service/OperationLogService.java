package com.yunshan.admin.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yunshan.admin.entity.Admin;
import com.yunshan.admin.entity.OperationLog;
import com.yunshan.admin.mapper.AdminMapper;
import com.yunshan.admin.mapper.OperationLogMapper;
import com.yunshan.common.interceptor.RequestTimingInterceptor;
import com.yunshan.shop.entity.Employee;
import com.yunshan.shop.mapper.EmployeeMapper;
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
 * 操作日志：写与查。<b>后台与商家共用一张表，用 source 区分</b>。
 *
 * <p>四条自我约束：
 * <ol>
 *   <li><b>写日志不允许影响业务</b>：任何异常都吞掉只打 warn —— 日志把下单搞挂是最荒谬的故障；</li>
 *   <li><b>参数必须脱敏</b>：密码类字段直接替换成 ***，其余截断到 500 字，避免把明文密钥写进库；</li>
 *   <li><b>名字存快照</b>：账号改名/删除后，历史日志仍要能读出「当时是谁」；</li>
 *   <li><b>source 必须写对</b>：两边 id 空间不同，标错来源等于把日志变成假证据。</li>
 * </ol>
 */
@Service
public class OperationLogService {

    private static final Logger log = LoggerFactory.getLogger(OperationLogService.class);

    private static final int PARAM_LIMIT = 500;
    private static final String[] SECRET_KEYS = {"password", "pwd", "token", "oldPassword", "newPassword"};

    private final OperationLogMapper operationLogMapper;
    private final AdminMapper adminMapper;
    private final EmployeeMapper employeeMapper;
    private final ObjectMapper objectMapper;

    public OperationLogService(OperationLogMapper operationLogMapper, AdminMapper adminMapper,
                               EmployeeMapper employeeMapper, ObjectMapper objectMapper) {
        this.operationLogMapper = operationLogMapper;
        this.adminMapper = adminMapper;
        this.employeeMapper = employeeMapper;
        this.objectMapper = objectMapper;
    }

    // ---------------- 后台（W4 起的既有调用方，签名保持不变） ----------------

    /** 无参数版：登录、查询这类不需要记 body 的动作。 */
    public void record(Long adminId, String module, String operation, boolean success) {
        record(adminId, module, operation, null, success);
    }

    public void record(Long adminId, String module, String operation, Object params, boolean success) {
        record(OperationLog.SOURCE_ADMIN, adminId, module, operation, params, success);
    }

    // ---------------- 商家（W6） ----------------

    /**
     * 商家侧写日志。
     *
     * <p>商家只会写自己的店，所以没有多租户 id 要传；`employeeId` 就是「谁」。
     * 名字取 employee.name 快照 —— 员工离职被删后日志仍读得出当时是谁。
     */
    public void recordShop(Long employeeId, String module, String operation, Object params, boolean success) {
        record(OperationLog.SOURCE_SHOP, employeeId, module, operation, params, success);
    }

    // ---------------- 统一写入 ----------------

    /**
     * 唯一写入入口。
     *
     * @param source admin / shop —— 决定 operatorId 按哪张表解释
     */
    public void record(String source, Long operatorId, String module, String operation,
                       Object params, boolean success) {
        try {
            String normalized = OperationLog.SOURCE_SHOP.equals(source)
                    ? OperationLog.SOURCE_SHOP : OperationLog.SOURCE_ADMIN;

            OperationLog entry = new OperationLog();
            entry.setSource(normalized);
            entry.setAdminId(operatorId == null ? 0L : operatorId);
            entry.setAdminName(nameOf(normalized, operatorId));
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
            log.warn("写操作日志失败 source={} module={} operation={}", source, module, operation, e);
        }
    }

    public Map<String, Object> page(String module, String keyword, Integer page, Integer size) {
        return page(module, keyword, null, page, size);
    }

    /**
     * 分页查询。
     *
     * @param source admin / shop / null（全部）—— 后台运维要能只看商家写操作
     */
    public Map<String, Object> page(String module, String keyword, String source, Integer page, Integer size) {
        int current = page == null || page < 1 ? 1 : page;
        int pageSize = size == null || size < 1 ? 20 : Math.min(size, 100);
        String kw = keyword == null || keyword.trim().isEmpty() ? null : keyword.trim();
        String src = normalizeSource(source);

        List<OperationLog> list = operationLogMapper.page(module, kw, src, (current - 1) * pageSize, pageSize);
        long total = operationLogMapper.count(module, kw, src);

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

    /** 非法来源值一律当「全部」，避免前端传错串就查不到东西。 */
    private String normalizeSource(String source) {
        if (source == null || source.trim().isEmpty()) {
            return null;
        }
        String trimmed = source.trim();
        if (OperationLog.SOURCE_ADMIN.equals(trimmed) || OperationLog.SOURCE_SHOP.equals(trimmed)) {
            return trimmed;
        }
        return null;
    }

    /** 按 source 去对应的表取名字：两边的 id 空间不同，查错表会得到别人。 */
    private String nameOf(String source, Long operatorId) {
        if (operatorId == null || operatorId <= 0) {
            return "系统";
        }
        if (OperationLog.SOURCE_SHOP.equals(source)) {
            Employee employee = employeeMapper.selectById(operatorId);
            return employee == null ? "未知员工(" + operatorId + ")" : employee.getName();
        }
        Admin admin = adminMapper.selectById(operatorId);
        return admin == null ? "未知账号(" + operatorId + ")" : admin.getName();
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
