package com.yunshan.admin.vo;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 后台账号视图：**永远不返回密码字段**，哪怕密文也不给前端看。
 */
@Data
public class AdminVO {

    private Long id;
    private String username;
    private String name;
    private String phone;
    /** 1 超级管理员 2 运营 */
    private Integer role;
    private Integer status;
    private LocalDateTime lastLoginTime;
    private LocalDateTime createTime;
}
