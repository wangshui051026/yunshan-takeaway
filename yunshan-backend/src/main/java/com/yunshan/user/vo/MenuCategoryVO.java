package com.yunshan.user.vo;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 菜单分组：一个分类 + 该分类下的在售内容。
 *
 * <p>菜品分类只填 {@code dishes}，套餐分类只填 {@code setmeals}，两个字段都<b>永远非 null</b>
 * （空数组而不是 null）—— 前端按 type 决定画哪种卡片，不需要判空。
 *
 * <p>为什么套餐也走同一个菜单接口、而不是另开一个 {@code /setmeal/menu}：
 * 分类的 sort 是菜单顺序的唯一来源，两套数组返回给前端合并，等于把排序规则复制到 JS 里，
 * 之后调顺序要改两个地方。一个接口、一个数组，前端只负责画。
 */
@Data
public class MenuCategoryVO {

    private Long id;
    private String name;

    /** 1 菜品分类 / 2 套餐分类。 */
    private Integer type;

    private List<DishVO> dishes = new ArrayList<>();

    private List<SetmealVO> setmeals = new ArrayList<>();

    public MenuCategoryVO() {
    }

    /** 菜品分类的构造口（原有调用方一直在用的那个）。 */
    public MenuCategoryVO(Long id, String name, Integer type, List<DishVO> dishes) {
        this.id = id;
        this.name = name;
        this.type = type;
        this.dishes = dishes == null ? new ArrayList<>() : dishes;
    }
}
