package com.yunshan.user.controller;

import com.yunshan.common.result.Result;
import com.yunshan.common.vo.LoginVO;
import com.yunshan.mock.MockSmsComponent;
import com.yunshan.user.dto.UserLoginDTO;
import com.yunshan.user.service.UserAuthService;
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

    public UserAuthController(UserAuthService userAuthService, MockSmsComponent mockSmsComponent) {
        this.userAuthService = userAuthService;
        this.mockSmsComponent = mockSmsComponent;
    }

    /** 获取验证码：本地模拟，固定 1234，直接返回便于演示。 */
    @GetMapping("/sms-code")
    public Result<String> smsCode(@RequestParam String phone) {
        return Result.ok(mockSmsComponent.sendCode(phone), "验证码已发送（本地模拟，固定 1234）");
    }

    @PostMapping("/login")
    public Result<LoginVO> login(@Valid @RequestBody UserLoginDTO dto) {
        return Result.ok(userAuthService.login(dto));
    }
}
