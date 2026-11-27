package com.yunshan.user.dto;

import lombok.Data;

import javax.validation.constraints.NotBlank;
import javax.validation.constraints.Pattern;
import javax.validation.constraints.Size;

/**
 * 新增 / 编辑收货地址。
 *
 * <p>只校验"必须能送到"的字段：联系人、手机号、详细地址。
 * 省市区允许为空（有些演示数据只写一句"XX 路 8 号"）。
 */
@Data
public class AddressDTO {

    @NotBlank(message = "联系人不能为空")
    @Size(max = 32, message = "联系人过长")
    private String consignee;

    @NotBlank(message = "手机号不能为空")
    @Pattern(regexp = "^1[3-9]\\d{9}$", message = "手机号格式不正确")
    private String phone;

    @Size(max = 32, message = "省份过长")
    private String province;

    @Size(max = 32, message = "城市过长")
    private String city;

    @Size(max = 32, message = "区县过长")
    private String district;

    @NotBlank(message = "详细地址不能为空")
    @Size(max = 128, message = "详细地址过长")
    private String detail;

    /** 标签：家 / 公司 / 学校，可空 */
    @Size(max = 16, message = "标签过长")
    private String label;

    /** 1 设为默认，0 不设；不传按 0 处理 */
    private Integer isDefault;
}
