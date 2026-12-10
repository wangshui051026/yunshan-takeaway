package com.yunshan.delivery.controller;

import com.yunshan.common.interceptor.AuthInterceptor;
import com.yunshan.common.result.Result;
import com.yunshan.delivery.service.DeliveryService;
import com.yunshan.delivery.service.RiderService;
import com.yunshan.delivery.vo.DeliveryOverviewVO;
import com.yunshan.delivery.vo.DeliveryTaskVO;
import com.yunshan.delivery.vo.DeliveryTrackVO;
import com.yunshan.delivery.vo.RiderRankVO;
import com.yunshan.delivery.vo.RiderVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 后台端配送监管（只读）。
 *
 * <p><b>为什么这里一个写方法都没有</b>：后台的定位是「看」，不是「操作」。
 * 派单、取货、送达都是商家现场的判断（哪个骑手在店里、餐做好没有），
 * 后台坐办公室的人看不到这些，给他按钮只会制造误操作。
 * 这是项目从 W4 起就定下的分工（后台只读），配送模块照同一个口径。
 *
 * <p>唯一的例外本来是「强制改派」，但改派需要知道现场情况（谁在附近、谁手上快空了），
 * 后台并不知道。真要介入，走的是「联系商家」这条业务动作，不是系统动作。
 *
 * <p>与商家端返回同一个 VO：后台看到的和商家看到的必须是同一份数据，
 * 否则「商家说派了、后台说没派」这种扯皮会永远查不清。
 */
@RestController
@RequestMapping("/api/admin/delivery")
public class AdminDeliveryController {

    private final DeliveryService deliveryService;
    private final RiderService riderService;

    public AdminDeliveryController(DeliveryService deliveryService, RiderService riderService) {
        this.deliveryService = deliveryService;
        this.riderService = riderService;
    }

    /** 配送总览。 */
    @GetMapping("/overview")
    public Result<DeliveryOverviewVO> overview() {
        return Result.ok(deliveryService.overview());
    }

    /** 全部配送任务（新单在前，最多 200 条）。 */
    @GetMapping("/task/list")
    public Result<List<DeliveryTaskVO>> tasks() {
        return Result.ok(deliveryService.allTasks());
    }

    /** 待派单列表（监管视角：哪单卡住了）。 */
    @GetMapping("/task/pending")
    public Result<List<DeliveryTaskVO>> pending() {
        return Result.ok(deliveryService.pendingList());
    }

    /** 全部骑手（花名册）。 */
    @GetMapping("/rider/list")
    public Result<List<RiderVO>> riders() {
        return Result.ok(riderService.list());
    }

    /** 骑手排行榜。 */
    @GetMapping("/rider/rank")
    public Result<List<RiderRankVO>> rank() {
        return Result.ok(riderService.rank());
    }

    /** 某订单的配送轨迹（处理顾客投诉时看「骑手到底走没走这条路」）。 */
    @GetMapping("/task/{orderId}/track")
    public Result<DeliveryTrackVO> track(@RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long adminId,
                                         @PathVariable Long orderId) {
        return Result.ok(deliveryService.track(orderId));
    }
}
