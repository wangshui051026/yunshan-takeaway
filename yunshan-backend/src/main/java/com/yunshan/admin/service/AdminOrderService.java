package com.yunshan.admin.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.yunshan.admin.mapper.AdminOrderQueryMapper;
import com.yunshan.common.constant.OrderStatus;
import com.yunshan.common.exception.BusinessException;
import com.yunshan.common.result.ErrorCode;
import com.yunshan.user.entity.Order;
import com.yunshan.user.entity.OrderDetail;
import com.yunshan.user.mapper.OrderDetailMapper;
import com.yunshan.user.mapper.OrderMapper;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 后台订单监控（W4）：全量列表 + 详情，只读。
 *
 * <p>为什么后台不提供「代商家退款」：退款要同时动订单、流水、厨房与骑手，
 * 后台多一个入口就多一条绕过状态机的路径。真出问题应该是「先给后台客服权限，
 * 由客服联系商家处理」，而不是后台直接改库。
 */
@Service
public class AdminOrderService {

    private final AdminOrderQueryMapper adminOrderQueryMapper;
    private final OrderMapper orderMapper;
    private final OrderDetailMapper orderDetailMapper;

    public AdminOrderService(AdminOrderQueryMapper adminOrderQueryMapper, OrderMapper orderMapper,
                             OrderDetailMapper orderDetailMapper) {
        this.adminOrderQueryMapper = adminOrderQueryMapper;
        this.orderMapper = orderMapper;
        this.orderDetailMapper = orderDetailMapper;
    }

    /** 列表：分页 + 状态/关键字筛选，附带各状态笔数（不受筛选影响）。 */
    public Map<String, Object> page(Integer status, String keyword, Integer page, Integer size) {
        int current = page == null || page < 1 ? 1 : page;
        int pageSize = size == null || size < 1 ? 20 : Math.min(size, 100);
        String kw = keyword == null || keyword.trim().isEmpty() ? null : keyword.trim();

        List<Order> orders = adminOrderQueryMapper.page(status, kw, (current - 1) * pageSize, pageSize);
        long total = adminOrderQueryMapper.count(status, kw);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("list", orders);
        result.put("total", total);
        result.put("page", current);
        result.put("size", pageSize);
        result.put("pages", (total + pageSize - 1) / pageSize);
        result.put("statusCounts", statusCounts());
        return result;
    }

    /** 详情：订单 + 明细 + 中文状态名，前端不用再维护一份状态字典。 */
    public Map<String, Object> detail(Long id) {
        Order order = id == null ? null : orderMapper.selectById(id);
        if (order == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "订单不存在");
        }
        List<OrderDetail> details = orderDetailMapper.selectList(
                new LambdaQueryWrapper<OrderDetail>().eq(OrderDetail::getOrderId, id));

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("order", order);
        result.put("statusText", OrderStatus.nameOf(order.getStatus() == null ? -1 : order.getStatus()));
        result.put("details", details);
        return result;
    }

    /** 7 态固定顺序输出、缺项补 0：分布条不能因为某态没有单就少一格。 */
    private List<Map<String, Object>> statusCounts() {
        Map<Integer, Integer> counts = new LinkedHashMap<>();
        for (Map<String, Object> row : adminOrderQueryMapper.statusCounts()) {
            Object status = row.get("status");
            Object count = row.get("c");
            if (status instanceof Number && count instanceof Number) {
                counts.put(((Number) status).intValue(), ((Number) count).intValue());
            }
        }
        List<Map<String, Object>> result = new ArrayList<>(7);
        for (int status = 1; status <= 7; status++) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("status", status);
            item.put("statusText", OrderStatus.nameOf(status));
            item.put("count", counts.getOrDefault(status, 0));
            result.add(item);
        }
        return result;
    }
}
