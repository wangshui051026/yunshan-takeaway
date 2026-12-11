package com.yunshan.stock.controller;

import com.yunshan.common.result.Result;
import com.yunshan.stock.service.DishStockService;
import com.yunshan.stock.vo.DishStockVO;
import com.yunshan.stock.vo.SoldoutRecordVO;
import com.yunshan.stock.vo.StockOverviewVO;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

/**
 * 后台端库存监管（/api/admin/stock/**）：<b>只读</b>。
 *
 * <p><b>后台为什么不能改库存</b>：和菜品一样，库存的写权限归商家端独占。
 * 后台一旦能改，商家就会遇到「我明明设了 50 份，怎么变成 10 份了」——
 * 这在课程演示里是能让人当场吵起来的问题。后台的定位是<b>发现异常</b>：
 * 哪道菜沽清了一整天没人管、哪道菜设了 999 份明显是误操作。
 *
 * <p>发现异常怎么办？后台打电话给商家，商家自己在商家端改。
 * 这条边界让「数据是谁改的」永远只有一个答案。
 *
 * <p>三个接口都是 GET，且都只有查询参数没有请求体——只读定位在路径和签名上就看得出来。
 */
@RestController
@RequestMapping("/api/admin/stock")
public class AdminStockController {

    private final DishStockService dishStockService;

    public AdminStockController(DishStockService dishStockService) {
        this.dishStockService = dishStockService;
    }

    /**
     * 库存列表（全店，按天）。
     *
     * <p>后台看的是「今天哪些菜设了离谱的量」：设成 0 是没管过（不限量），
     * 设成 99999 很可能是手滑多打了个 9。列表里两个极端都在，
     * 后台不用自己算就能看出来。
     */
    @GetMapping("/list")
    public Result<List<DishStockVO>> list(
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return Result.ok(dishStockService.listByDate(date));
    }

    /** 库存总览：和商家端同一组数字，只是后台用来做横向比较与异常发现。 */
    @GetMapping("/overview")
    public Result<StockOverviewVO> overview(
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return Result.ok(dishStockService.overview(date));
    }

    /**
     * 沽清记录：后台核对「商家说的沽清」与「系统记录的沽清」是否一致。
     *
     * <p>这是后台最有价值的一个接口——顾客投诉「明明有菜却说卖完了」时，
     * 后台能查到那道菜几点几分被谁以什么原因关掉。
     */
    @GetMapping("/soldout-records")
    public Result<List<SoldoutRecordVO>> soldoutRecords(
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return Result.ok(dishStockService.soldoutRecords(date));
    }
}
