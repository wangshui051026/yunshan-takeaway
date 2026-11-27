package com.yunshan.admin.controller;

import com.yunshan.admin.entity.OperationLog;
import com.yunshan.admin.service.OperationLogService;
import com.yunshan.common.interceptor.AuthInterceptor;
import com.yunshan.common.result.Result;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 操作日志查询（W4）。运营与超管都能看 —— 看不见日志的审计等于没有审计。
 */
@RestController
@RequestMapping("/api/admin/log")
public class AdminLogController {

    private final OperationLogService operationLogService;

    public AdminLogController(OperationLogService operationLogService) {
        this.operationLogService = operationLogService;
    }

    @GetMapping("/list")
    public Result<Map<String, Object>> list(@RequestParam(required = false) String module,
                                            @RequestParam(required = false) String keyword,
                                            @RequestParam(required = false) Integer page,
                                            @RequestParam(required = false) Integer size) {
        return Result.ok(operationLogService.page(module, keyword, page, size));
    }

    /** 模块选项由后端给：前端写死一份，将来加模块必然漏改。 */
    @GetMapping("/modules")
    public Result<List<String>> modules() {
        return Result.ok(java.util.Arrays.asList("账号", "订单", "菜品", "配置", "登录"));
    }

    /** 顶部小统计：最近 24 小时的日志条数。 */
    @GetMapping("/summary")
    public Result<Map<String, Object>> summary(@RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long adminId) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("lastDay", operationLogService.lastDayCount());
        return Result.ok(data);
    }
}
