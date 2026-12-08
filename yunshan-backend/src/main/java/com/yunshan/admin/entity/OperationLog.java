package com.yunshan.admin.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 操作日志。只记「谁在什么时候对什么做了什么」，不记业务明细。
 *
 * <p>{@code adminName} 是快照：账号改名或删除后，历史日志仍要能读出「当时是谁」。
 *
 * <p><b>W6 加的 source</b>：后台与商家共用这张表，但两边的人员 id 空间不同 ——
 * `admin.id = 3` 与 `employee.id = 3` 是两个不同的人。没有 source 这一列，
 * 「#3 是谁」就变成猜谜。老数据（W4/W5 写的）全部是 admin，默认值兜住了。
 */
@Data
@TableName("operation_log")
public class OperationLog {

    /** 后台操作。 */
    public static final String SOURCE_ADMIN = "admin";
    /** 商家操作。 */
    public static final String SOURCE_SHOP = "shop";

    @TableId(type = IdType.AUTO)
    private Long id;

    /** admin 后台 / shop 商家。 */
    private String source;

    /** 操作人 id —— 按 source 解释：admin 时是 admin.id，shop 时是 employee.id。 */
    private Long adminId;

    private String adminName;
    /** 订单 / 菜品 / 套餐 / 账号 / 配置 */
    private String module;
    private String operation;
    private String requestUri;
    /** 已脱敏的请求参数，超长截断 */
    private String params;
    private String ip;
    /** 1 成功 0 失败 */
    private Integer result;
    private Integer costMs;
    private LocalDateTime createTime;
}
