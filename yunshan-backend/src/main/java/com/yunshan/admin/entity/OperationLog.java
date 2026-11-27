package com.yunshan.admin.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 后台操作日志。只记「谁在什么时候对什么做了什么」，不记业务明细。
 *
 * <p>{@code admin_name} 是快照：账号改名或删除后，历史日志仍要能读出当时是谁。
 */
@Data
@TableName("operation_log")
public class OperationLog {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long adminId;
    private String adminName;
    /** 订单 / 菜品 / 账号 / 配置 */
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
