package com.yunshan.user.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 口味分组（前端渲染成一行可选 chip）。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class FlavorGroupVO {

    /** 分组名：辣度 / 忌口 / 主食选择 */
    private String name;

    /** 可选值 */
    private List<String> values;

    /** 是否必选：忌口类可选，其余必选 */
    private boolean required;
}
