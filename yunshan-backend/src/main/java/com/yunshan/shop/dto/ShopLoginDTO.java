package com.yunshan.shop.dto;

import lombok.Data;

import javax.validation.constraints.NotBlank;

/**
 * 商家端登录。
 */
@Data
public class ShopLoginDTO {

    @NotBlank(message = "用户名不能为空")
    private String username;

    @NotBlank(message = "密码不能为空")
    private String password;
}
