package com.yunshan.user.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * 顾客端套餐视图（菜单与详情共用）。
 *
 * <p>{@code dishList} 在菜单里只带名称与份数（够卡片显示"含 3 件"），
 * 详情才带图片与单价 —— 与菜品口味「菜单只给 hasFlavor、详情才给分组」是同一条取舍。
 */
@Data
public class SetmealVO {

    private Long id;
    private String name;
    private Long categoryId;
    private BigDecimal price;
    private String image;
    private String description;
    private Integer status;

    /** 含几道菜（不是几份），卡片角标用它。 */
    private Integer dishKinds;

    /** 单品合计与优惠额：详情页画"原价划线 + 省 ¥X"。 */
    private BigDecimal originalPrice;
    private BigDecimal discount;

    /** 内含清单；菜单接口只填 name/copies，详情接口补齐 image/price。 */
    private List<Item> dishes = new ArrayList<>();

    @Data
    public static class Item {
        private Long dishId;
        private String name;
        private Integer copies;
        private String image;
        private BigDecimal price;
    }
}
