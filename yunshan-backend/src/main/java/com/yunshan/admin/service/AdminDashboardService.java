package com.yunshan.admin.service;

import com.yunshan.admin.mapper.AdminStatsMapper;
import com.yunshan.admin.vo.AdminOverviewVO;
import com.yunshan.common.constant.OrderStatus;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 后台总览聚合。
 *
 * <p>带 10 秒进程内缓存：总览页会定时刷新，而这些聚合都走全表扫描，
 * 不做缓存等于让一个浏览器每 10 秒压一次数据库。缓存只在单实例内，多实例部署时各算各的，
 * 对"看板"这类弱一致场景足够。
 */
@Service
public class AdminDashboardService {

    private static final int TREND_DAYS = 7;
    private static final int TOP_DISH_LIMIT = 5;
    private static final long CACHE_MILLIS = 10_000L;
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    private final AdminStatsMapper statsMapper;

    private volatile AdminOverviewVO cached;
    private volatile long cachedAt;

    public AdminDashboardService(AdminStatsMapper statsMapper) {
        this.statsMapper = statsMapper;
    }

    public AdminOverviewVO overview() {
        long now = System.currentTimeMillis();
        AdminOverviewVO snapshot = cached;
        if (snapshot != null && now - cachedAt < CACHE_MILLIS) {
            return snapshot;
        }
        synchronized (this) {
            if (cached != null && System.currentTimeMillis() - cachedAt < CACHE_MILLIS) {
                return cached;
            }
            AdminOverviewVO fresh = load();
            cached = fresh;
            cachedAt = System.currentTimeMillis();
            return fresh;
        }
    }

    private AdminOverviewVO load() {
        AdminOverviewVO vo = new AdminOverviewVO();

        AdminOverviewVO.Summary summary = new AdminOverviewVO.Summary();
        summary.setTodayOrders(statsMapper.countTodayOrders());
        summary.setTodayPaidAmount(nullSafe(statsMapper.sumTodayPaidAmount()));
        summary.setWaitingAccept(statsMapper.countWaitingAccept());
        summary.setTodayNewUsers(statsMapper.countTodayNewUsers());
        summary.setTotalOrders(statsMapper.countTotalOrders());
        summary.setTotalPaidAmount(nullSafe(statsMapper.sumTotalPaidAmount()));
        vo.setSummary(summary);

        vo.setStatuses(fillStatuses(statsMapper.statusDistribution()));
        vo.setTrend(fillTrend(statsMapper.trend(TREND_DAYS - 1)));
        vo.setTopDishes(statsMapper.topDishes(TOP_DISH_LIMIT));
        return vo;
    }

    /** 7 态按固定顺序输出（1→7），没单的状态补 0，前端不用自己兜底。 */
    private List<AdminOverviewVO.StatusSlice> fillStatuses(List<AdminOverviewVO.StatusSlice> rows) {
        Map<Integer, Long> counts = new HashMap<>();
        if (rows != null) {
            for (AdminOverviewVO.StatusSlice row : rows) {
                counts.put(row.getStatus(), row.getCount());
            }
        }
        List<AdminOverviewVO.StatusSlice> result = new ArrayList<>();
        for (Integer status : OrderStatus.allNames().keySet()) {
            AdminOverviewVO.StatusSlice slice = new AdminOverviewVO.StatusSlice();
            slice.setStatus(status);
            slice.setStatusText(OrderStatus.nameOf(status));
            slice.setCount(counts.getOrDefault(status, 0L));
            result.add(slice);
        }
        result.sort((a, b) -> Integer.compare(a.getStatus(), b.getStatus()));
        return result;
    }

    /** 补齐近 7 天里没有订单的日期，否则折线会"跳日"。 */
    private List<AdminOverviewVO.TrendPoint> fillTrend(List<AdminOverviewVO.TrendPoint> rows) {
        Map<String, AdminOverviewVO.TrendPoint> byDate = new HashMap<>();
        if (rows != null) {
            for (AdminOverviewVO.TrendPoint row : rows) {
                byDate.put(row.getDate(), row);
            }
        }
        List<AdminOverviewVO.TrendPoint> result = new ArrayList<>();
        LocalDate today = LocalDate.now();
        for (int i = TREND_DAYS - 1; i >= 0; i--) {
            String key = today.minusDays(i).format(DAY);
            AdminOverviewVO.TrendPoint point = byDate.get(key);
            if (point == null) {
                point = new AdminOverviewVO.TrendPoint();
                point.setDate(key);
                point.setOrderCount(0L);
                point.setPaidAmount(BigDecimal.ZERO);
            } else {
                point.setPaidAmount(nullSafe(point.getPaidAmount()));
            }
            result.add(point);
        }
        return result;
    }

    private BigDecimal nullSafe(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }
}
