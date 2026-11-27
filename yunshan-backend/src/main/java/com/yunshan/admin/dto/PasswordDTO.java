package com.yunshan.admin.dto;

import lombok.Data;

import javax.validation.constraints.NotBlank;
import javax.validation.constraints.Size;

/** 改密码入参：独立于资料编辑，避免「改手机号顺手清了密码」。 */
@Data
public class PasswordDTO {

    @NotBlank(message = "请填写新密码")
    @Size(min = 6, max = 32, message = "密码 6~32 位")
    private String password;
}
