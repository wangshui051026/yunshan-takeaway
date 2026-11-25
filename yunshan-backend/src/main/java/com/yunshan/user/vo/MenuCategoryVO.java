package com.yunshan.user.vo;

import com.yunshan.shop.entity.Dish;
import lombok.AllArgsConstructor;
import lombok.Data;

import java.util.List;

/**
 * 菜单分组：一个分类 + 该分类下的在售菜品。
 */
@Data
@AllArgsConstructor
public class MenuCategoryVO {

    private Long id;
    private String name;
    private Integer type;
    private List<Dish> dishes;
}
