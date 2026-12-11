package com.yunshan.stock.controller;

import com.yunshan.common.result.Result;
import com.yunshan.stock.service.DishStockService;
import com.yunshan.stock.vo.DishStockVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 顾客端库存查询（/api/user/stock/**）：<b>只读</b>。
 *
 * <p>顾客只关心一件事：「这道菜我现在还能不能点、还剩几份」。
 * 所以这里只暴露两个读接口，没有任何写入口——库存的写权限归商家端独占，
 * 和菜品写权限的归属是同一个原则（顾客不能改菜单，自然也不能改库存）。
 *
 * <p><b>为什么不让顾客端直接读商家列表接口</b>：那个 VO 带 {@code dishStatus}、
 * {@code soldoutReason}、总销量百分比这类经营字段，是给商家做决策用的。
 * 顾客看到「已沽清」会去追问原因，看到「售出 87%」会以为在催单。
 * 两端各自一个精简 VO，字段少但每个都有用。
 *
 * <p>不返回「总量」给顾客：让顾客看到「今天进了 100 份，还剩 3 份」没有好处，
 * 只会引来「为什么不多备一点」的投诉。顾客只需要「还能不能点」。
 */
@RestController
@RequestMapping("/api/user/stock")
public class UserStockController {

    private final DishStockService dishStockService;

    public UserStockController(DishStockService dishStockService) {
        this.dishStockService = dishStockService;
    }

    /**
     * 单道菜今日剩余（点餐页「仅剩 N 份」）。
     *
     * <p>返回的 {@code remainCount} 为 null 表示<b>不限量</b>——
     * 前端判 null 就不显示「仅剩」文案。不要把它当 0 处理，
     * 那会让所有不限量的菜都显示成「已售完」。
     *
     * <p>{@code soldout = true} 表示不能下单：可能是商家沽清，也可能是卖完了。
     * 前端据此把「加入购物车」按钮置灰。
     */
    @GetMapping("/dish/{dishId}")
    public Result<DishStockVO> dish(@PathVariable Long dishId) {
        return Result.ok(dishStockService.detail(dishId, null));
    }

    /**
     * 批量查（菜单页一次拿全，避免每个菜品卡片发一个请求）。
     *
     * <p>{@code dishIds} 用逗号分隔，如 {@code ?dishIds=1,2,3}。
     * 用 {@code String} 接再自己切分，而不直接用 {@code List<Long>}：
     * 前端拼串是常态，Spring 对 {@code List<Long>} 的逗号解析在不同版本行为不一致，
     * 自己切能保证「1,2,3」「1, 2, 3」「1,,2」三种写法都能正确处理。
     *
     * <p>非法片段直接跳过而不是整体报错：菜单页有 20 道菜，不该因为其中一个 id
     * 拼错就让整页库存都显示不出来。跳过的菜在前端表现为「没有库存信息」，
     * 按不限量展示，是能接受的降级。
     */
    @GetMapping("/batch")
    public Result<Map<Long, DishStockVO>> batch(@RequestParam(required = false) String dishIds) {
        return Result.ok(dishStockService.batch(parseIds(dishIds), null));
    }

    /**
     * 解析逗号分隔的 id 串。
     *
     * <p>逐个 {@code try-catch}：{@code Long.parseLong("abc")} 会抛
     * {@code NumberFormatException}，那是运行时异常，会让整个请求变成 500。
     * 一个拼错的 id 不值得让顾客的菜单页报错。
     */
    private List<Long> parseIds(String raw) {
        List<Long> ids = new ArrayList<>();
        if (raw == null || raw.trim().isEmpty()) {
            return ids;
        }
        for (String part : raw.split(",")) {
            String trimmed = part.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            try {
                ids.add(Long.parseLong(trimmed));
            } catch (NumberFormatException ignored) {
                // 单个 id 非法：跳过它，其余照常查
            }
        }
        return ids;
    }
}
