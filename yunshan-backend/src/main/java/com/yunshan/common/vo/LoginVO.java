package com.yunshan.common.vo;

import lombok.AllArgsConstructor;
import lombok.Data;

/**
 * 三端登录统一返回体。
 */
@Data
@AllArgsConstructor
public class LoginVO {

    private String token;
    private String audience;
    private Long id;
    private String name;
    private long expireMinutes;
}
