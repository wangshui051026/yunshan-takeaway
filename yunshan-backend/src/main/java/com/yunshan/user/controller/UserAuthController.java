package com.yunshan.user.controller;

import com.yunshan.common.exception.BusinessException;
import com.yunshan.common.result.ErrorCode;
import com.yunshan.common.result.Result;
import com.yunshan.common.security.RateLimiter;
import com.yunshan.common.vo.LoginVO;
import com.yunshan.mock.MockSmsComponent;
import com.yunshan.user.dto.UserLoginDTO;
import com.yunshan.user.service.UserAuthService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import javax.validation.Valid;

/**
 * 顾客端登录（U-01）。
 */
@RestController
@RequestMapping("/api/user/auth")
public class UserAuthController {

    private final UserAuthService userAuthService;
    private final MockSmsComponent mockSmsComponent;
    private final RateLimiter rateLimiter;

    @Value("${yunshan.rate-limit.sms-per-minute:1}")
    private int smsPerMinute;

    @Value("${yunshan.rate-limit.sms-per-hour:5}")
    private int smsPerHour;

    @Value("${yunshan.rate-limit.login-per-minute:10}")
    private int loginPerMinute;

    public UserAuthController(UserAuthService userAuthService, MockSmsComponent mockSmsComponent,
                              RateLimiter rateLimiter) {
        this.userAuthService = userAuthService;
        this.mockSmsComponent = mockSmsComponent;
        this.rateLimiter = rateLimiter;
    }

    /** 获取验证码：本地模拟，固定 1234，直接返回便于演示。 */
    @GetMapping("/sms-code")
    public Result<String> smsCode(@RequestParam String phone) {
        // 同一手机号 60 秒一次、每小时 5 次，挡住短信轰炸
        if (!rateLimiter.allow("sms:60s:" + phone, smsPerMinute, 60_000L)
                || !rateLimiter.allow("sms:1h:" + phone, smsPerHour, 3_600_000L)) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "验证码发送过于频繁，请稍后再试");
        }
        return Result.ok(mockSmsComponent.sendCode(phone), "验证码已发送（本地模拟，固定 1234）");
    }

    @PostMapping("/login")
    public Result<LoginVO> login(@Valid @RequestBody UserLoginDTO dto) {
        // 同一手机号每分钟最多 10 次登录尝试，挡住撞库
        if (!rateLimiter.allow("login:" + dto.getPhone(), loginPerMinute, 60_000L)) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "尝试过于频繁，请 1 分钟后再试");
        }
        return Result.ok(userAuthService.login(dto));
    }
}
