package com.yunshan.user.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

/**
 * 菜单里的菜品视图：菜品本身 + 评分汇总（避免前端再查一次）。
 */
@Data
public class DishVO {

    private Long id;
    private String name;
    private Long categoryId;
    private BigDecimal price;
    private String image;
    private String description;
    private Integer status;
    private Integer sort;

    /** 平均分，保留一位小数；无评价时为 null。 */
    private BigDecimal rating;
    private Integer reviewCount;

    /** 口味分组；详情接口返回，菜单接口为 null（列表不需要，省流量）。 */
    private List<FlavorGroupVO> flavors;

    /** 该菜是否需要选规格：菜单上的「＋」据此改成「选规格」 */
    private boolean hasFlavor;
}
