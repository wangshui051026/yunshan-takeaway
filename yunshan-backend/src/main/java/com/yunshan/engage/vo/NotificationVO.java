package com.yunshan.engage.vo;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 站内消息视图。
 *
 * <p>{@code readFlag} 用 Boolean 而不是 Integer 对外：前端只关心「要不要显示红点」，
 * 传 0/1 会让小程序里到处出现 {@code === 0} 的魔法判断。库里仍是 TINYINT，
 * 转换在这里做一次。
 *
 * <p>{@code typeText} 由后端给：消息中心的「订单/优惠券/系统」标签
 * 与 enum 一一对应，前端再写一份映射迟早与后端漂移。
 */
@Data
public class NotificationVO {

    private Long id;

    /** 1 订单 2 优惠券 3 系统 4 积分。 */
    private Integer type;

    /** 类型中文名。 */
    private String typeText;

    private String title;

    private String content;

    /** 关联业务 id；点开时跳详情用，纯公告为 null。 */
    private Long relatedId;

    /** true 已读 / false 未读。 */
    private Boolean readFlag;

    private LocalDateTime createTime;
}
