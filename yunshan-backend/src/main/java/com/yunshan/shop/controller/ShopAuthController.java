package com.yunshan.shop.controller;

import com.yunshan.common.exception.BusinessException;
import com.yunshan.common.result.ErrorCode;
import com.yunshan.common.result.Result;
import com.yunshan.common.security.RateLimiter;
import com.yunshan.common.vo.LoginVO;
import com.yunshan.shop.dto.ShopLoginDTO;
import com.yunshan.shop.service.ShopAuthService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.validation.Valid;

/**
 * 商家端登录（M-01）。
 */
@RestController
@RequestMapping("/api/shop/auth")
public class ShopAuthController {

    private final ShopAuthService shopAuthService;
    private final RateLimiter rateLimiter;

    @Value("${yunshan.rate-limit.shop-login-per-minute:8}")
    private int shopLoginPerMinute;

    public ShopAuthController(ShopAuthService shopAuthService, RateLimiter rateLimiter) {
        this.shopAuthService = shopAuthService;
        this.rateLimiter = rateLimiter;
    }

    @PostMapping("/login")
    public Result<LoginVO> login(@Valid @RequestBody ShopLoginDTO dto) {
        if (!rateLimiter.allow("shop-login:" + dto.getUsername(), shopLoginPerMinute, 60_000L)) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "尝试过于频繁，请 1 分钟后再试");
        }
        return Result.ok(shopAuthService.login(dto));
    }
}
