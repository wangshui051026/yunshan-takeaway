package com.yunshan.shop.vo;

import lombok.Data;

import java.util.List;

/**
 * 商家端分类视图：分类 + 菜品数 + 菜品列表（一次拉完，省得前端再请求一轮）。
 */
@Data
public class ShopCategoryVO {

    private Long id;
    private Integer type;
    private String name;
    private Integer sort;
    private Integer status;

    /** 该分类下菜品数（不含已删除） */
    private Integer dishCount;

    /** 该分类下菜品；只看分类层级时可为空 */
    private List<ShopDishVO> dishes;
}
