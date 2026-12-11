package com.yunshan.delivery.dto;

import lombok.Data;

import javax.validation.constraints.NotBlank;
import javax.validation.constraints.Pattern;
import javax.validation.constraints.Size;

/**
 * 骑手新增 / 编辑入参。
 *
 * <p>只有两个业务字段，是刻意压到最小的：骑手不是「后台账号」，
 * 不需要密码、权限、角色 —— 他的所有动作都在派单与送达那两个接口里，
 * 身份由商家端代操作。真正的骑手 App 登录是另一个话题（需要独立的 JWT audience），
 * 现在硬塞进来只会让人以为已经有了。
 *
 * <p><b>不带 status</b>：上下线是独立动作（{@code /rider/{id}/status}）。
 * 如果编辑表单里也能改状态，商家改个电话号码顺手就把人配置成离线了，
 * 结果当天所有自动派单都派不出去，而且没人知道为什么。
 *
 * <p>手机号用正则而不只是 {@code @NotBlank}：这是骑手唯一的联系方式，
 * 录错一位就等于「这单联系不上骑手」。前端也校验，但后端必须自己再校验一遍 ——
 * 前端校验只是体验，不是约束。
 */
@Data
public class RiderDTO {

    @NotBlank(message = "请填写骑手姓名")
    @Size(max = 32, message = "姓名最多 32 个字")
    private String name;

    /**
     * 11 位手机号，1 开头，第二位 3–9。
     *
     * <p>只做格式校验不做真实性校验（不发短信）：这是课程设计环境，
     * 发真短信是红线；格式对就够用了。
     */
    @NotBlank(message = "请填写骑手手机号")
    @Pattern(regexp = "^1[3-9]\\d{9}$", message = "手机号格式不正确，请填 11 位大陆手机号")
    private String phone;
}
