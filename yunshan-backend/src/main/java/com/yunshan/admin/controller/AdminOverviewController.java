package com.yunshan.admin.controller;

import com.yunshan.admin.service.AdminDashboardService;
import com.yunshan.admin.vo.AdminOverviewVO;
import com.yunshan.common.interceptor.AuthInterceptor;
import com.yunshan.common.result.Result;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 后台总览（W1 登录壳的数据来源）。
 */
@RestController
@RequestMapping("/api/admin/overview")
public class AdminOverviewController {

    private final AdminDashboardService dashboardService;

    public AdminOverviewController(AdminDashboardService dashboardService) {
        this.dashboardService = dashboardService;
    }

    @GetMapping
    public Result<AdminOverviewVO> overview(
            @RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long adminId) {
        return Result.ok(dashboardService.overview());
    }
}
