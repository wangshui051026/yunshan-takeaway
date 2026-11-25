package com.yunshan.shop.controller;

import com.yunshan.common.result.Result;
import com.yunshan.common.vo.LoginVO;
import com.yunshan.shop.dto.ShopLoginDTO;
import com.yunshan.shop.service.ShopAuthService;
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

    public ShopAuthController(ShopAuthService shopAuthService) {
        this.shopAuthService = shopAuthService;
    }

    @PostMapping("/login")
    public Result<LoginVO> login(@Valid @RequestBody ShopLoginDTO dto) {
        return Result.ok(shopAuthService.login(dto));
    }
}
