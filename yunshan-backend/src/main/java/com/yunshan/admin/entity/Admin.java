package com.yunshan.admin.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 后台管理员账号（A-01 要求独立账号体系，不复用 employee）。
 *
 * <p>密码字段永不进响应体（{@link JsonIgnore}），避免顺手序列化出去。
 */
@Data
@TableName("admin")
public class Admin {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String username;

    @JsonIgnore
    private String password;

    private String name;
    private String phone;

    /** 1 超级管理员 2 运营 */
    private Integer role;

    /** 1 启用 0 停用（停用即时失效） */
    private Integer status;

    private LocalDateTime lastLoginTime;

    @TableLogic
    private Integer deleted;

    private LocalDateTime createTime;
    private LocalDateTime updateTime;
    private Long createUser;
    private Long updateUser;
}
