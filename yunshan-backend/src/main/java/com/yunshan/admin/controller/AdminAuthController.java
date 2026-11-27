package com.yunshan.admin.controller;

import com.yunshan.admin.dto.AdminLoginDTO;
import com.yunshan.admin.service.AdminAuthService;
import com.yunshan.common.exception.BusinessException;
import com.yunshan.common.result.ErrorCode;
import com.yunshan.common.result.Result;
import com.yunshan.common.security.RateLimiter;
import com.yunshan.common.vo.LoginVO;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.validation.Valid;

/**
 * 后台端登录（A-01）。
 */
@RestController
@RequestMapping("/api/admin/auth")
public class AdminAuthController {

    private final AdminAuthService adminAuthService;
    private final RateLimiter rateLimiter;

    @Value("${yunshan.rate-limit.admin-login-per-minute:5}")
    private int adminLoginPerMinute;

    public AdminAuthController(AdminAuthService adminAuthService, RateLimiter rateLimiter) {
        this.adminAuthService = adminAuthService;
        this.rateLimiter = rateLimiter;
    }

    @PostMapping("/login")
    public Result<LoginVO> login(@Valid @RequestBody AdminLoginDTO dto) {
        // 后台权限最高，撞库成本必须抬起来：1 分钟 5 次
        if (!rateLimiter.allow("admin-login:" + dto.getUsername(), adminLoginPerMinute, 60_000L)) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "尝试过于频繁，请 1 分钟后再试");
        }
        return Result.ok(adminAuthService.login(dto));
    }
}
