package com.yunshan.engage.controller;

import com.yunshan.common.interceptor.AuthInterceptor;
import com.yunshan.common.result.Result;
import com.yunshan.engage.service.NotificationService;
import com.yunshan.engage.vo.NotificationVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 顾客端站内消息中心。
 *
 * <p>未读数单独一个接口（{@code /unread-count}）而不是塞进列表响应里：
 * 小程序 tabBar 红点在切前台时就要刷新，那时候并不需要拉整个列表。
 * 两个需求分开两个接口，各自都能走索引，谁也不拖累谁。
 */
@RestController
@RequestMapping("/api/user/notification")
public class UserNotificationController {

    private final NotificationService notificationService;

    public UserNotificationController(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    /**
     * 我的消息。
     *
     * @param type     1 订单 2 优惠券 3 系统 4 积分；不传为全部
     * @param readFlag true 只看已读 / false 只看未读 / 不传为全部
     */
    @GetMapping("/list")
    public Result<List<NotificationVO>> list(
            @RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long userId,
            @RequestParam(required = false) Integer type,
            @RequestParam(required = false) Boolean readFlag) {
        return Result.ok(notificationService.listMine(userId, type, readFlag));
    }

    /** 未读数（小程序红点）。 */
    @GetMapping("/unread-count")
    public Result<Map<String, Object>> unreadCount(
            @RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long userId) {
        int count = notificationService.unreadCount(userId);
        Map<String, Object> data = new java.util.LinkedHashMap<>();
        data.put("count", count);
        return Result.ok(data);
    }

    /** 标记单条已读。 */
    @PostMapping("/{id}/read")
    public Result<Boolean> markRead(@RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long userId,
                                    @PathVariable Long id) {
        notificationService.markRead(userId, id);
        return Result.ok(Boolean.TRUE, "已标记为已读");
    }

    /** 全部已读，返回本次真正标记掉的条数。 */
    @PostMapping("/read-all")
    public Result<Integer> markAllRead(@RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long userId) {
        int affected = notificationService.markAllRead(userId);
        return Result.ok(affected, affected > 0 ? "已全部标记为已读" : "没有未读消息");
    }

    /** 删除一条消息。 */
    @PostMapping("/{id}/delete")
    public Result<Boolean> delete(@RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long userId,
                                  @PathVariable Long id) {
        notificationService.delete(userId, id);
        return Result.ok(Boolean.TRUE, "已删除");
    }
}
