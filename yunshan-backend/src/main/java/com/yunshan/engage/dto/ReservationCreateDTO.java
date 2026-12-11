package com.yunshan.engage.dto;

import lombok.Data;

import javax.validation.Valid;
import javax.validation.constraints.NotBlank;
import javax.validation.constraints.NotEmpty;
import javax.validation.constraints.NotNull;
import javax.validation.constraints.Pattern;
import javax.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;

/**
 * 创建预约单的入参。
 *
 * <p>校验只做「格式对不对」，业务规则（未来 7 天内、营业时段、时段没用完）
 * 全部在 {@code ReservationService.create} 里判 —— 因为那些规则要查库，
 * 写成注解校验就只能把 DB 查询塞进 ConstraintValidator，反而更乱。
 *
 * <p><b>为什么不收 amount</b>：金额由后端按菜品单价重算（铁律一）。
 * 前端就算传了也只会被忽略，不如直接不开口子。
 */
@Data
public class ReservationCreateDTO {

    @NotBlank(message = "请填写取餐人姓名")
    @Size(max = 32, message = "取餐人姓名不能超过 32 个字")
    private String consignee;

    @NotBlank(message = "请填写联系电话")
    @Pattern(regexp = "^1[3-9]\\d{9}$", message = "手机号格式不正确，请填 11 位大陆手机号")
    private String phone;

    @NotNull(message = "请选择预约日期")
    private LocalDate reserveDate;

    /** 时段字符串，如 {@code 12:00}；取值域由营业时段常量约束，这里只拦空值。 */
    @NotBlank(message = "请选择预约时段")
    private String reserveTime;

    /** 1 到店自取 2 配送；不传按到店自取处理。 */
    private Integer pickupType = 1;

    @Valid
    @NotEmpty(message = "请至少选择一个菜品或套餐")
    private List<ReservationItemDTO> items;

    @Size(max = 255, message = "备注不能超过 255 个字")
    private String remark;
}
