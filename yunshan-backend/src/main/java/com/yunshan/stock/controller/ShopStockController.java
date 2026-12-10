package com.yunshan.stock.controller;

import com.yunshan.common.interceptor.AuthInterceptor;
import com.yunshan.common.result.Result;
import com.yunshan.stock.dto.SoldoutDTO;
import com.yunshan.stock.dto.StockSetDTO;
import com.yunshan.stock.service.DishStockService;
import com.yunshan.stock.vo.DishStockVO;
import com.yunshan.stock.vo.SoldoutRecordVO;
import com.yunshan.stock.vo.StockOverviewVO;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import javax.validation.Valid;
import java.time.LocalDate;
import java.util.List;

/**
 * 商家端库存与沽清（/api/shop/stock/**）。
 *
 * <p><b>为什么单独一个 Controller 而不是塞进 ShopDishController</b>：
 * 库存是「按天的经营状态」，菜品是「菜单的长期配置」。两者的读写频率、
 * 权限关注点、数据生命周期都不同（库存 30 天后归档，菜品永久保留）。
 * 混在一个 Controller 里，改库存接口就得重新看一遍菜品接口的测试。
 *
 * <p><b>审计切面覆盖不到这里</b>：{@code ShopAuditAspect} 的切点是
 * {@code com.yunshan.shop.controller..*}，本类在 {@code com.yunshan.stock.controller} 下。
 * 这是刻意的：本类的每个写操作都已经自带更精确的留痕——
 * 沽清/恢复写 {@code stock_soldout_record}（含操作人、原因），
 * 设置库存写业务日志。再进一层通用的 {@code operation_log} 只会重复。
 * 如果将来要求统一进 operation_log，把本类挪进 shop.controller 即可，但要知道
 * 那样沽清会在两张表里各留一份。
 *
 * <p>参数里的 {@code date} 一律可省略（省略即今天）：商家九成操作都是针对今天，
 * 强制传日期只会让前端每个调用都拼一次 {@code new Date()}，还容易拼错时区。
 * 格式用 {@code yyyy-MM-dd}（{@code LocalDate} 的 ISO 默认格式）。
 */
@RestController
@RequestMapping("/api/shop/stock")
public class ShopStockController {

    private final DishStockService dishStockService;

    public ShopStockController(DishStockService dishStockService) {
        this.dishStockService = dishStockService;
    }

    /**
     * 库存列表：某天所有在售菜品 + 各自库存。
     *
     * @param date 库存日期，省略为今天
     */
    @GetMapping("/list")
    public Result<List<DishStockVO>> list(
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return Result.ok(dishStockService.listByDate(date));
    }

    /** 库存总览：在售 / 已沽清 / 低库存 / 今日总销量。 */
    @GetMapping("/overview")
    public Result<StockOverviewVO> overview(
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return Result.ok(dishStockService.overview(date));
    }

    /**
     * 设置当日库存总量。
     *
     * <p>成功提示写清「0 表示不限量」——这是最容易误解的一个输入，
     * 商家填 0 以为「今天不卖了」，实际是「今天管够」，两种结果的差距很大。
     */
    @PostMapping("/set")
    public Result<DishStockVO> set(@Valid @RequestBody StockSetDTO dto) {
        DishStockVO vo = dishStockService.setStock(dto.getDishId(), LocalDate.now(), dto.getTotalStock());
        String msg = dto.getTotalStock() == 0
                ? "已设为不限量"
                : "已设置今日总量 " + dto.getTotalStock() + " 份";
        return Result.ok(vo, msg);
    }

    /**
     * 沽清（关掉这道菜）。
     *
     * <p>操作人从 {@code @RequestAttribute} 取——拦截器已经验过令牌并放进了请求属性。
     * 不用 {@code LoginContext}：本项目的 Service 不碰 HttpServletRequest，
     * 由 Controller 把 id 当普通参数传下去，Service 才可能被定时任务和测试直接调用。
     */
    @PostMapping("/soldout")
    public Result<DishStockVO> soldout(
            @RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long userId,
            @Valid @RequestBody SoldoutDTO dto) {
        DishStockVO vo = dishStockService.soldout(dto.getDishId(), LocalDate.now(), dto.getReason(), userId);
        // 提示里带一句「购物车已清理」：商家不知道系统动了顾客的购物车，
        // 等顾客来投诉「我的购物车怎么空了」就晚了
        return Result.ok(vo, "已沽清，顾客端将无法下单，相关购物车已清理");
    }

    /** 恢复售卖。 */
    @PostMapping("/restore")
    public Result<DishStockVO> restore(
            @RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long userId,
            @Valid @RequestBody SoldoutDTO dto) {
        DishStockVO vo = dishStockService.restore(dto.getDishId(), LocalDate.now(), userId);
        return Result.ok(vo, "已恢复售卖");
    }

    /** 沽清操作记录：谁在几点把哪道菜关了、为什么。 */
    @GetMapping("/soldout-records")
    public Result<List<SoldoutRecordVO>> soldoutRecords(
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return Result.ok(dishStockService.soldoutRecords(date));
    }

    /**
     * 低库存预警：剩余少于 {@code threshold} 份。
     *
     * @param threshold 阈值，省略为 5 份。传 0 或负数时 service 回落到默认值
     *                  （不报错：这是筛选参数，筛错了最坏是「提醒多了几道菜」）
     */
    @GetMapping("/low-stock")
    public Result<List<DishStockVO>> lowStock(
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(required = false, defaultValue = "5") Integer threshold) {
        return Result.ok(dishStockService.lowStockList(date, threshold == null ? 5 : threshold));
    }
}
