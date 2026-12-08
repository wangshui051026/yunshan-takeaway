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
                                            @RequestParam(required = false) String source,
                                            @RequestParam(required = false) Integer page,
                                            @RequestParam(required = false) Integer size) {
        // source 为空 = 全部；admin = 只看后台；shop = 只看商家（W6）
        return Result.ok(operationLogService.page(module, keyword, source, page, size));
    }

    /**
     * 模块选项由后端给：前端写死一份，将来加模块必然漏改。
     *
     * <p>返回的是<b>实际存库的模块值</b>（路径段：dish / setmeal / order …）。
     * 曾经为了兼容 W4 时代存中文名的老日志而把中文也列进来，结果筛选条上
     * 出现「account / 账号」「order / 订单」这样成对的重复项，看着像 bug。
     * 现在的做法：只列英文（新日志全用路径段），老日志在「全部」里仍能翻到。
     */
    @GetMapping("/modules")
    public Result<List<String>> modules() {
        return Result.ok(java.util.Arrays.asList(
                "order", "dish", "setmeal", "category", "account", "config", "login"));
    }

    /**
     * 来源选项也由后端给：admin / shop。
     * 前端给出「全部 / 后台 / 商家」三个筛选键，不必知道表里的存储值。
     */
    @GetMapping("/sources")
    public Result<List<Map<String, String>>> sources() {
        Map<String, String> all = new LinkedHashMap<>();
        all.put("value", "");
        all.put("label", "全部来源");
        Map<String, String> admin = new LinkedHashMap<>();
        admin.put("value", "admin");
        admin.put("label", "后台");
        Map<String, String> shop = new LinkedHashMap<>();
        shop.put("value", "shop");
        shop.put("label", "商家");
        return Result.ok(java.util.Arrays.asList(all, admin, shop));
    }

    /** 顶部小统计：最近 24 小时的日志条数。 */
    @GetMapping("/summary")
    public Result<Map<String, Object>> summary(@RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long adminId) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("lastDay", operationLogService.lastDayCount());
        return Result.ok(data);
    }
}
