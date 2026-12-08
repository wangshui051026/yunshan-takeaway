package com.yunshan.admin.dto;

import lombok.Data;

import javax.validation.constraints.NotBlank;
import javax.validation.constraints.Pattern;
import javax.validation.constraints.Size;

/**
 * 后台账号新增/编辑入参。
 *
 * <p>编辑时 {@code password} 忽略（改密码走单独接口）—— 把改资料和改密码混在一个表单里，
 * 很容易出现「改个手机号顺手把密码重置成空」的事故。
 */
@Data
public class AdminAccountDTO {

    @NotBlank(message = "登录名不能为空")
    @Size(min = 3, max = 32, message = "登录名 3~32 位")
    @Pattern(regexp = "^[a-zA-Z0-9_]+$", message = "登录名只能是字母、数字、下划线")
    private String username;

    /** 仅新增时使用；编辑忽略 */
    @Size(min = 6, max = 32, message = "密码 6~32 位")
    private String password;

    @NotBlank(message = "姓名不能为空")
    @Size(max = 32, message = "姓名最多 32 个字")
    private String name;

    @Pattern(regexp = "^$|^1[3-9]\\d{9}$", message = "手机号格式不正确")
    private String phone;

    /** 1 超级管理员 2 运营 */
    private Integer role;

    /** 1 启用 0 停用 */
    private Integer status;
}
