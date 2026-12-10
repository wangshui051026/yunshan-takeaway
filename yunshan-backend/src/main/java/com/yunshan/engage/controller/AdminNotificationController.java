package com.yunshan.engage.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.yunshan.common.exception.BusinessException;
import com.yunshan.common.result.ErrorCode;
import com.yunshan.common.result.Result;
import com.yunshan.engage.entity.Notification;
import com.yunshan.engage.mapper.NotificationMapper;
import com.yunshan.engage.service.NotificationService;
import com.yunshan.engage.vo.NotificationVO;
import com.yunshan.user.entity.User;
import com.yunshan.user.mapper.UserMapper;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 后台端站内消息管理：给指定用户发通知、看通知统计。
 *
 * <p>路径前缀 {@code /api/admin/**} 保证只有后台令牌能调。
 *
 * <p>本类把 {@code NotificationMapper} 与 {@code UserMapper} 直接注进来做统计，
 * 而不是硬塞进 {@link NotificationService}：那是顾客侧服务，
 * 里面每个方法都带「只能操作自己的消息」的语义；后台需要的按用户维度聚合
 * 是另一种关切，混进去会让那边的越权语义变模糊。
 */
@RestController
@RequestMapping("/api/admin/notification")
public class AdminNotificationController {

    private final NotificationService notificationService;
    private final NotificationMapper notificationMapper;
    private final UserMapper userMapper;

    public AdminNotificationController(NotificationService notificationService,
                                       NotificationMapper notificationMapper,
                                       UserMapper userMapper) {
        this.notificationService = notificationService;
        this.notificationMapper = notificationMapper;
        this.userMapper = userMapper;
    }

    /** 后台发通知的入参：一次只发一个人，不做群发。 */
    public static class SendDTO {
        private Long userId;
        /** 1 订单 2 优惠券 3 系统 4 积分；不传按 3 系统。 */
        private Integer type;
        private String title;
        private String content;
        private Long relatedId;

        public Long getUserId() {
            return userId;
        }

        public void setUserId(Long userId) {
            this.userId = userId;
        }

        public Integer getType() {
            return type;
        }

        public void setType(Integer type) {
            this.type = type;
        }

        public String getTitle() {
            return title;
        }

        public void setTitle(String title) {
            this.title = title;
        }

        public String getContent() {
            return content;
        }

        public void setContent(String content) {
            this.content = content;
        }

        public Long getRelatedId() {
            return relatedId;
        }

        public void setRelatedId(Long relatedId) {
            this.relatedId = relatedId;
        }
    }

    /**
     * 给指定用户发一条通知。
     *
     * <p>先校验用户存在：给不存在的 id 发消息只会产生孤儿数据，
     * 而且后台操作者需要知道「这个人不存在」而不是以为发成功了。
     */
    @PostMapping("/send")
    public Result<Map<String, Object>> send(@RequestBody SendDTO dto) {
        if (dto == null || dto.getUserId() == null) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "请指定接收通知的用户");
        }
        if (dto.getTitle() == null || dto.getTitle().trim().isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "通知标题不能为空");
        }
        User user = userMapper.selectById(dto.getUserId());
        if (user == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "用户不存在，请核对用户 id");
        }

        Notification notification = notificationService.send(dto.getUserId(),
                dto.getType() == null ? Notification.TYPE_SYSTEM : dto.getType(),
                dto.getTitle(), dto.getContent(), dto.getRelatedId());

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("id", notification.getId());
        data.put("userId", notification.getUserId());
        data.put("title", notification.getTitle());
        return Result.ok(data, "通知已发送给「" + user.getNickname() + "」");
    }

    /**
     * 通知统计。
     *
     * <p>返回总条数与未读条数。为什么只统计这两个：
     * 运营看的是「发了多少、还有多少没人看」，按类型拆分的饼图属于报表范畴，
     * 需要的是另一套按时间的聚合，硬塞进这个接口只会让它变慢。
     *
     * @param userId 传了就只看该用户；不传看全站
     */
    @GetMapping("/stats")
    public Result<Map<String, Object>> stats(@RequestParam(required = false) Long userId) {
        LambdaQueryWrapper<Notification> totalQuery = new LambdaQueryWrapper<>();
        LambdaQueryWrapper<Notification> unreadQuery = new LambdaQueryWrapper<>();
        if (userId != null) {
            totalQuery.eq(Notification::getUserId, userId);
            unreadQuery.eq(Notification::getUserId, userId);
        }
        unreadQuery.eq(Notification::getReadFlag, 0);

        Long total = notificationMapper.selectCount(totalQuery);
        Long unread = notificationMapper.selectCount(unreadQuery);

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("userId", userId);
        data.put("total", total == null ? 0L : total);
        data.put("unread", unread == null ? 0L : unread);
        data.put("read", (total == null ? 0L : total) - (unread == null ? 0L : unread));
        return Result.ok(data);
    }

    /**
     * 某个用户的消息列表（后台视角）。
     *
     * <p>复用 NotificationService.listMine：它按 user_id 过滤，
     * 后台带上目标 userId 调用正好是想要的效果，不必再写一份查询。
     */
    @GetMapping("/list")
    public Result<List<NotificationVO>> list(@RequestParam Long userId) {
        return Result.ok(notificationService.listMine(userId, null, null));
    }
}
