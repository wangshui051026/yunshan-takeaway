package com.yunshan.common.vo;

import lombok.AllArgsConstructor;
import lombok.Data;

/**
 * 三端登录统一返回体。
 *
 * <p>{@code role} 仅后台端使用（1 超级管理员 2 运营）；学员端与商家端传 null，
 * 由 Jackson 的 non_null 策略省略，不影响既有前端契约。
 */
@Data
@AllArgsConstructor
public class LoginVO {

    private String token;
    private String audience;
    private Long id;
    private String name;
    private long expireMinutes;
    private Integer role;
}
