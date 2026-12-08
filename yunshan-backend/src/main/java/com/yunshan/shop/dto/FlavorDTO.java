package com.yunshan.shop.dto;

import lombok.Data;

import javax.validation.constraints.NotBlank;
import javax.validation.constraints.NotEmpty;
import javax.validation.constraints.Size;
import java.util.List;

/**
 * 口味分组入参。
 *
 * <p>{@code required} 只用于回显：库里没有这一列，判定规则是「名字含『忌口』即为选填」，
 * 与 {@link com.yunshan.shop.service.FlavorService} 一致。商家传了也只是被忽略，
 * 免得前端以为改这个字段能改行为。
 */
@Data
public class FlavorDTO {

    @NotBlank(message = "口味名不能为空")
    @Size(max = 32, message = "口味名最多 32 个字")
    private String name;

    @NotEmpty(message = "口味至少给一个可选值")
    @Size(max = 12, message = "单个口味最多 12 个可选值")
    private List<String> values;

    private Boolean required;
}
