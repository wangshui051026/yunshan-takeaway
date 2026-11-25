package com.yunshan.user.dto;

import lombok.Data;

import javax.validation.constraints.NotBlank;

/**
 * 顾客登录：本地模拟微信登录，手机号 + 固定验证码 1234。
 */
@Data
public class UserLoginDTO {

    @NotBlank(message = "手机号不能为空")
    private String phone;

    @NotBlank(message = "验证码不能为空")
    private String code;
}
