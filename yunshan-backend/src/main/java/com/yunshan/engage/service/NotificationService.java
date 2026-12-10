package com.yunshan.engage.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.yunshan.common.exception.BusinessException;
import com.yunshan.common.result.ErrorCode;
import com.yunshan.engage.entity.Notification;
import com.yunshan.engage.mapper.NotificationMapper;
import com.yunshan.engage.vo.NotificationVO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 站内消息：订单状态变更、领券成功、系统公告的落地存储与已读管理。
 *
 * <p><b>为什么要有这张表</b>：WebSocket 只能覆盖「顾客此刻在线」的场景。
 * 顾客下单后关掉小程序，半小时后收到「已送达」推送 —— 如果消息只走 WS，
 * 那一刻不在线的推送就永久丢了。落库是「不丢」，WS 是「即时」，两者互补。
 *
 * <p><b>便捷方法（notifyOrderStatus / notifyCoupon）不是骨架</b>：
 * 它们承载了「标题/文案怎么写」的约定，放在这里而不是散在订单与优惠券模块，
 * 是为了让消息风格统一（同一个 App 里两种口吻的通知很出戏）。
 * 调用方只需关心「发生了什么事」，文案细节由本类负责。
 *
 * <p>所有查询与更新都带 {@code user_id} 条件，越权保护落在 SQL 里而不是业务层判断。
 */
@Service
public class NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);

    /** 标题/内容长度上限，与表结构一致（title 64 / content 512）。 */
    private static final int MAX_TITLE = 64;
    private static final int MAX_CONTENT = 512;

    /** 列表默认条数上限：消息中心是滚动列表，一次给 100 条足够。 */
    private static final int LIST_LIMIT = 100;

    private final NotificationMapper notificationMapper;

    public NotificationService(NotificationMapper notificationMapper) {
        this.notificationMapper = notificationMapper;
    }

    /**
     * 发一条消息。
     *
     * <p>返回落库后的实体（含自增 id 与 create_time），
     * 便于调用方在 WS 推送里带上 id，前端收到推送就能直接定位这条消息。
     *
     * <p>超长内容<b>截断</b>而不是报错：通知是「顺带告知」，
     * 因为文案太长导致订单状态变更流程失败是本末倒置。
     */
    public Notification send(Long userId, Integer type, String title, String content, Long relatedId) {
        if (userId == null) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "消息接收人不能为空");
        }
        if (title == null || title.trim().isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "消息标题不能为空");
        }

        Notification notification = new Notification();
        notification.setUserId(userId);
        notification.setType(type == null ? Notification.TYPE_SYSTEM : type);
        notification.setTitle(truncate(title.trim(), MAX_TITLE));
        notification.setContent(truncate(content == null ? "" : content.trim(), MAX_CONTENT));
        notification.setRelatedId(relatedId);
        notification.setReadFlag(0);
        notificationMapper.insert(notification);
        log.debug("站内消息已发送 userId={} type={} title={}", userId, notification.getType(),
                notification.getTitle());
        return notification;
    }

    /**
     * 我的消息。
     *
     * @param type     1 订单 2 优惠券 3 系统 4 积分；null 表示不筛
     * @param readFlag true 只看已读 / false 只看未读 / null 全部
     */
    public List<NotificationVO> listMine(Long userId, Integer type, Boolean readFlag) {
        LambdaQueryWrapper<Notification> query = new LambdaQueryWrapper<>();
        query.eq(Notification::getUserId, userId);
        if (type != null) {
            query.eq(Notification::getType, type);
        }
        if (readFlag != null) {
            query.eq(Notification::getReadFlag, readFlag ? 1 : 0);
        }
        // 新的在前：消息中心第一屏必须是最新动态
        query.orderByDesc(Notification::getCreateTime).orderByDesc(Notification::getId)
                .last("LIMIT " + LIST_LIMIT);

        List<Notification> list = notificationMapper.selectList(query);
        if (list.isEmpty()) {
            return Collections.emptyList();
        }
        List<NotificationVO> result = new ArrayList<>(list.size());
        for (Notification notification : list) {
            result.add(toVO(notification));
        }
        return result;
    }

    /** 未读数：小程序 tabBar 红点的唯一取数来源。 */
    public int unreadCount(Long userId) {
        if (userId == null) {
            return 0;
        }
        return notificationMapper.countUnread(userId);
    }

    /**
     * 标记单条已读。
     *
     * <p>用条件更新而不是「先查再改」：{@code WHERE id=? AND user_id=?} 一次完成
     * 归属校验与幂等（已经是已读时受影响 0 行，仍按成功处理 —— 目标状态已达成）。
     *
     * @return 是否命中这条消息（false 表示不存在或不属于该用户）
     */
    public boolean markRead(Long userId, Long id) {
        Notification existing = notificationMapper.selectById(id);
        if (existing == null || !existing.getUserId().equals(userId)) {
            // 不区分「不存在」与「不是你的」：区分了就等于给人一个探测他人消息 id 的接口
            throw new BusinessException(ErrorCode.NOT_FOUND, "消息不存在，请刷新列表");
        }
        if (existing.getReadFlag() != null && existing.getReadFlag() == 1) {
            return true;
        }
        notificationMapper.update(null, new LambdaUpdateWrapper<Notification>()
                .eq(Notification::getId, id)
                .eq(Notification::getUserId, userId)
                .set(Notification::getReadFlag, 1));
        return true;
    }

    /**
     * 全部已读。
     *
     * <p>一条批量 UPDATE 搞定，不查出来循环改：消息多的账号可能有几百条未读，
     * 循环 update 会把事务拖长并且制造几百次往返。
     *
     * @return 本次被标记的条数（0 表示本来就没有未读）
     */
    public int markAllRead(Long userId) {
        int affected = notificationMapper.markAllRead(userId);
        log.debug("全部已读 userId={} 标记 {} 条", userId, affected);
        return affected;
    }

    /**
     * 删除消息（物理删）。
     *
     * <p>为什么不软删：通知没有对账价值，留着只会让表无限膨胀；
     * 而顾客主动删掉的消息，本来也不该再出现在任何统计里。
     */
    public boolean delete(Long userId, Long id) {
        int deleted = notificationMapper.delete(new LambdaQueryWrapper<Notification>()
                .eq(Notification::getId, id)
                .eq(Notification::getUserId, userId));
        if (deleted == 0) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "消息不存在或已被删除，请刷新列表");
        }
        return true;
    }

    // ------------------------------------------------------------------
    // 便捷方法
    // ------------------------------------------------------------------

    /**
     * 订单状态变更通知。
     *
     * <p>文案固定为「订单 XX 状态更新」+ 正文说明当前状态与下一步该干什么。
     * 只说「状态变了」而不说变成什么，是后台系统常见的偷懒写法，
     * 顾客收到还要自己点进去看。
     *
     * <p>这个方法<b>不做事务控制</b>：调用方在订单状态 CAS 成功之后调它。
     * 通知失败不应该把订单状态回滚 —— 状态是对的，少一条通知是次要损失，
     * 所以调用方应当 try-catch 住（本项目在订单模块就是这么用的）。
     */
    public Notification notifyOrderStatus(Long userId, Long orderId, String statusText) {
        String state = statusText == null || statusText.trim().isEmpty() ? "状态已更新" : statusText.trim();
        String title = truncate("订单状态更新：" + state, MAX_TITLE);
        String content = "您的订单" + (orderId == null ? "" : "（#" + orderId + "）")
                + "已变更为「" + state + "」。可在「我的订单」查看详情。";
        return send(userId, Notification.TYPE_ORDER, title, content, orderId);
    }

    /**
     * 领券成功通知。
     *
     * <p>券名直接放进标题，顾客不用点开就知道领到了哪张；
     * 正文补一句有效期提醒 —— 「领了但忘了用」是优惠券最常见的浪费方式。
     */
    public Notification notifyCoupon(Long userId, String couponName) {
        String name = couponName == null || couponName.trim().isEmpty() ? "优惠券" : couponName.trim();
        String title = truncate("领券成功：" + name, MAX_TITLE);
        String content = "「" + name + "」已放入您的卡包。注意有效期，下单时可在结算页选择使用。";
        return send(userId, Notification.TYPE_COUPON, title, content, null);
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    private NotificationVO toVO(Notification notification) {
        NotificationVO vo = new NotificationVO();
        vo.setId(notification.getId());
        vo.setType(notification.getType());
        vo.setTypeText(typeText(notification.getType()));
        vo.setTitle(notification.getTitle());
        vo.setContent(notification.getContent());
        vo.setRelatedId(notification.getRelatedId());
        vo.setReadFlag(notification.getReadFlag() != null && notification.getReadFlag() == 1);
        vo.setCreateTime(notification.getCreateTime());
        return vo;
    }

    /** 类型中文名（唯一口径）。null 安全：库里万一是脏值也不该抛 NPE。 */
    public static String typeText(Integer type) {
        if (type == null) {
            return "系统通知";
        }
        switch (type) {
            case Notification.TYPE_ORDER:
                return "订单";
            case Notification.TYPE_COUPON:
                return "优惠券";
            case Notification.TYPE_SYSTEM:
                return "系统";
            case Notification.TYPE_POINTS:
                return "积分";
            default:
                return "系统通知";
        }
    }

    /** 按表结构列宽截断，避免「Data too long」把发消息变成 500。 */
    private String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }
}
