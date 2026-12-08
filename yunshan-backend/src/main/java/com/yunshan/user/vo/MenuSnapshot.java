package com.yunshan.user.vo;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 菜单快照 —— 只为缓存序列化用的包装类。
 *
 * <p>为什么不直接把 {@code List<MenuCategoryVO>} 塞进缓存：Jackson 反序列化
 * 泛型集合需要 {@code TypeReference} 才能还原元素类型，而 {@code CacheAsideReader}
 * 的签名是 {@code Class<T>}。包一层具名类既解决类型问题，也让 Redis 里的 JSON
 * 带一个明确的顶层键（{@code {"categories":[...]}}），排查时一眼看出是什么。
 */
@Data
public class MenuSnapshot {

    private List<MenuCategoryVO> categories = new ArrayList<>();

    public MenuSnapshot() {
    }

    public MenuSnapshot(List<MenuCategoryVO> categories) {
        this.categories = categories == null ? new ArrayList<>() : categories;
    }
}
