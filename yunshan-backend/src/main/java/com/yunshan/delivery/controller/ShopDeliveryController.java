package com.yunshan.delivery.controller;

import com.yunshan.common.interceptor.AuthInterceptor;
import com.yunshan.common.result.Result;
import com.yunshan.delivery.dto.AssignDTO;
import com.yunshan.delivery.service.DeliveryService;
import com.yunshan.delivery.vo.DeliveryOverviewVO;
import com.yunshan.delivery.vo.DeliveryTaskVO;
import com.yunshan.delivery.vo.DeliveryTrackVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.validation.Valid;
import java.util.List;

/**
 * 商家端配送管理：总览、待派单、派单、取货、送达、取消、轨迹。
 *
 * <p><b>为什么所有写操作都按 {@code orderId} 定位，而不是任务 id</b>：
 * 商家的心智模型是「这一单怎么还没送」，他手上的信息是订单号。
 * 让他先查任务 id 再操作，等于强迫他把两套编号对上；而
 * {@code uk_delivery_order} 保证「订单 → 任务」是唯一的，用订单号定位没有歧义。
 *
 * <p>路径里的 {@code orderId} 就是订单 id。轨迹接口把订单 id 拼进路径
 * （{@code /{orderId}/track}）而不是 {@code /track?orderId=}：
 * 轨迹是「某单」的属性，放进路径语义更清楚，也更好做缓存键。
 */
@RestController
@RequestMapping("/api/shop/delivery")
public class ShopDeliveryController {

    private final DeliveryService deliveryService;

    public ShopDeliveryController(DeliveryService deliveryService) {
        this.deliveryService = deliveryService;
    }

    /** 配送总览：运力、待派、今日完成、平均时长与距离。 */
    @GetMapping("/overview")
    public Result<DeliveryOverviewVO> overview() {
        return Result.ok(deliveryService.overview());
    }

    /** 待派单列表（等最久的排最前）。 */
    @GetMapping("/pending")
    public Result<List<DeliveryTaskVO>> pending() {
        return Result.ok(deliveryService.pendingList());
    }

    /**
     * 补建配送任务。
     *
     * <p>正常流程是支付成功后自动建（见订单模块的支付回调），这个接口是补口：
     * 演示环境手工造数据、或某次自动建失败时，商家能自己补一条。
     * 幂等：已经有任务就直接返回那一条，不会重复插。
     */
    @PostMapping("/task/{orderId}")
    public Result<DeliveryTaskVO> createTask(@RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long userId,
                                             @PathVariable Long orderId) {
        deliveryService.createTask(orderId);
        return Result.ok(deliveryService.detail(orderId), "配送任务已创建");
    }

    /** 自动派单：挑在线且在手单最少的骑手。 */
    @PostMapping("/{orderId}/auto-assign")
    public Result<DeliveryTaskVO> autoAssign(@RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long userId,
                                             @PathVariable Long orderId) {
        return Result.ok(deliveryService.autoAssign(orderId), "已自动派给最闲的骑手");
    }

    /** 手动派单：商家指定骑手。 */
    @PostMapping("/assign")
    public Result<DeliveryTaskVO> manualAssign(@RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long userId,
                                               @Valid @RequestBody AssignDTO dto) {
        return Result.ok(deliveryService.manualAssign(dto.getOrderId(), dto.getRiderId()), "已派单");
    }

    /** 骑手取货：任务 2→3，订单 3→4。 */
    @PostMapping("/{orderId}/pickup")
    public Result<DeliveryTaskVO> pickup(@RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long userId,
                                         @PathVariable Long orderId) {
        return Result.ok(deliveryService.pickup(orderId), "已取货，开始配送");
    }

    /** 骑手送达：任务 3→4，订单 4→5，骑手在手数 −1、累计 +1。 */
    @PostMapping("/{orderId}/arrive")
    public Result<DeliveryTaskVO> arrive(@RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long userId,
                                         @PathVariable Long orderId) {
        return Result.ok(deliveryService.arrive(orderId), "已送达");
    }

    /** 取消配送（仅待派 / 已派可取消）。 */
    @PostMapping("/{orderId}/cancel")
    public Result<DeliveryTaskVO> cancel(@RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long userId,
                                         @PathVariable Long orderId) {
        return Result.ok(deliveryService.cancel(orderId), "配送已取消");
    }

    /** 某订单的配送轨迹（起点门店 → 上报点 → 收货地址估算位置）。 */
    @GetMapping("/{orderId}/track")
    public Result<DeliveryTrackVO> track(@RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long userId,
                                         @PathVariable Long orderId) {
        return Result.ok(deliveryService.track(orderId));
    }
}
