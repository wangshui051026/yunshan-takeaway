package com.yunshan.shop.controller;

import com.yunshan.common.result.Result;
import com.yunshan.shop.service.ShopStatsService;
import com.yunshan.shop.vo.ShopStatsVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 商家端经营统计（M-07）。
 */
@RestController
@RequestMapping("/api/shop/stats")
public class ShopStatsController {

    private final ShopStatsService shopStatsService;

    public ShopStatsController(ShopStatsService shopStatsService) {
        this.shopStatsService = shopStatsService;
    }

    /**
     * @param days 趋势天数，7~90，默认 7
     */
    @GetMapping("/overview")
    public Result<ShopStatsVO> overview(@RequestParam(required = false) Integer days) {
        return Result.ok(shopStatsService.overview(days));
    }
}
