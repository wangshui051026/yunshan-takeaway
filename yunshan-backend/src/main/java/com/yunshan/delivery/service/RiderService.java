package com.yunshan.delivery.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.yunshan.common.exception.BusinessException;
import com.yunshan.common.result.ErrorCode;
import com.yunshan.delivery.dto.RiderDTO;
import com.yunshan.delivery.entity.Rider;
import com.yunshan.delivery.mapper.DeliveryTaskMapper;
import com.yunshan.delivery.mapper.RiderMapper;
import com.yunshan.delivery.vo.RiderRankVO;
import com.yunshan.delivery.vo.RiderVO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 骑手管理：花名册 CRUD、上下线、可接单列表、排行榜。
 *
 * <p>这一层管的是「人」，{@link DeliveryService} 管的是「单」。
 * 拆开是因为两者的规则完全不同：骑手的规则是<b>身份</b>（手机号唯一、不能带着单下班），
 * 任务的规则是<b>状态机</b>（只能单向流转、必须 CAS）。混在一个类里，
 * 改派单逻辑时很容易顺手把骑手的删除条件也改坏。
 *
 * <p>三条规则在这里落地，每条都对应一个真实会发生的错误操作：
 * <ol>
 *   <li><b>手机号唯一</b>：两个人共用一个号，催单电话永远打到同一个人手机上；</li>
 *   <li><b>有在手单不能删</b>：删了之后那几单的 {@code rider_id} 指向一个不存在的骑手，
 *       配送页显示「骑手：空」，顾客那边还在等餐 —— 这是数据事故，不是操作失误；</li>
 *   <li><b>有在手单不能下线</b>：下班和删除不同，但后果一样，单会没人送。
 *       所以下线的守卫放在 SQL 的 WHERE 里（见 {@code RiderMapper.goOffline}）。</li>
 * </ol>
 */
@Service
public class RiderService {

    private static final Logger log = LoggerFactory.getLogger(RiderService.class);

    private final RiderMapper riderMapper;
    private final DeliveryTaskMapper deliveryTaskMapper;

    public RiderService(RiderMapper riderMapper, DeliveryTaskMapper deliveryTaskMapper) {
        this.riderMapper = riderMapper;
        this.deliveryTaskMapper = deliveryTaskMapper;
    }

    /**
     * 骑手花名册。
     *
     * <p>排序：在线优先 → 在手单少的优先 → id 升序。
     * 这正好是商家派单时扫视的顺序：先看谁在上班，再看谁比较闲。
     *
     * <p>{@code todayDone} 逐人查一次（{@code countTodayDone}）。骑手是十几个人量级，
     * 十几次走主键索引的 count 比写一个复杂的分组 JOIN 更直白；
     * 如果哪天骑手真涨到几百人，再换成一次 GROUP BY 汇总。
     */
    public List<RiderVO> list() {
        List<Rider> riders = riderMapper.selectList(new LambdaQueryWrapper<Rider>()
                .orderByAsc(Rider::getStatus)
                .orderByAsc(Rider::getCurrentOrders)
                .orderByAsc(Rider::getId));
        List<RiderVO> result = new ArrayList<>(riders.size());
        for (Rider rider : riders) {
            result.add(toVO(rider, riderMapper.countTodayDone(rider.getId())));
        }
        return result;
    }

    /**
     * 新增骑手。
     *
     * <p>查重走 {@code selectByPhoneIncludeDeleted} 而不是普通查询：
     * 唯一索引 {@code uk_rider_phone} 对逻辑删除的行同样生效。
     * 如果这里只查未删除的，用户会遇到「列表里没有这个人，但就是建不进去」的鬼故事。
     */
    @Transactional(rollbackFor = Exception.class)
    public RiderVO create(RiderDTO dto) {
        String phone = dto.getPhone().trim();
        Rider existing = riderMapper.selectByPhoneIncludeDeleted(phone);
        if (existing != null) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, phoneConflictMessage(existing, phone));
        }

        Rider rider = new Rider();
        rider.setName(dto.getName().trim());
        rider.setPhone(phone);
        // 新建的骑手默认在线且空闲：招进来就是要用的，默认离线还得让人多点一次
        rider.setStatus(Rider.STATUS_IDLE);
        rider.setCurrentOrders(0);
        rider.setTotalOrders(0);
        rider.setRating(new BigDecimal("5.00"));
        try {
            riderMapper.insert(rider);
        } catch (DuplicateKeyException e) {
            // 并发下两个请求同时过查重：唯一索引是最后一道闸，撞了就把真实原因说清楚
            log.warn("新增骑手手机号冲突 phone={}", phone, e);
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    "手机号 " + phone + " 已被其他骑手占用，请核实后再试");
        }
        log.info("新增骑手 id={} name={} phone={}", rider.getId(), rider.getName(), rider.getPhone());
        return toVO(riderMapper.selectById(rider.getId()), 0);
    }

    /** 编辑骑手（只改姓名与手机号；状态与计数不在这里动，见上面的类注释）。 */
    @Transactional(rollbackFor = Exception.class)
    public RiderVO update(Long riderId, RiderDTO dto) {
        Rider rider = require(riderId);
        String phone = dto.getPhone().trim();
        Rider samePhone = riderMapper.selectByPhoneIncludeDeleted(phone);
        if (samePhone != null && !samePhone.getId().equals(riderId)) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, phoneConflictMessage(samePhone, phone));
        }

        rider.setName(dto.getName().trim());
        rider.setPhone(phone);
        try {
            // updateById 只更新非空字段；这里 name/phone 一定非空，其余保持原值
            riderMapper.updateById(rider);
        } catch (DuplicateKeyException e) {
            log.warn("编辑骑手手机号冲突 riderId={} phone={}", riderId, phone, e);
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    "手机号 " + phone + " 已被其他骑手占用，请核实后再试");
        }
        log.info("编辑骑手 id={} name={} phone={}", riderId, rider.getName(), rider.getPhone());
        return toVO(riderMapper.selectById(riderId), riderMapper.countTodayDone(riderId));
    }

    /**
     * 可接单骑手：在线且在手单数 < 5，按在手单数升序。
     *
     * <p>派单页的候选下拉框直接用它，{@link DeliveryService#autoAssign} 也用同一句 SQL ——
     * 「谁可以接单」只有这一个定义，不会出现「下拉里能选、自动派单却派给他」的错位。
     */
    public List<RiderVO> listAvailable() {
        List<Rider> riders = riderMapper.selectAvailable(Rider.MAX_LOAD);
        List<RiderVO> result = new ArrayList<>(riders.size());
        for (Rider rider : riders) {
            result.add(toVO(rider, riderMapper.countTodayDone(rider.getId())));
        }
        return result;
    }

    /**
     * 上线 / 下线。
     *
     * <p><b>下线为什么可能失败</b>：手上还有单的骑手不能下线。这个判定用
     * {@code goOffline} 的 WHERE 条件完成，而不是「先查 current_orders 再判断」——
     * 查完到改之间刚好被派一单，人就在带着单的状态下消失了。
     * UPDATE 影响 0 行时再回读一次，只为把「他还有几单」写进提示里。
     *
     * <p><b>上线为什么可能变成「配送中」</b>：重新上线时如果他手上还有单
     * （下线失败但主动改状态、或历史数据），真实状态就是配送中，不能显示成空闲 ——
     * 那会让派单页把他排到最前面，而他已经背着单了。
     *
     * @param status 只接受 1（上线/空闲）与 3（离线），其余值直接拒
     */
    @Transactional(rollbackFor = Exception.class)
    public RiderVO setStatus(Long riderId, int status) {
        if (status != Rider.STATUS_IDLE && status != Rider.STATUS_OFFLINE) {
            throw new BusinessException(ErrorCode.PARAM_ERROR,
                    "骑手状态只能是 1 上线或 3 离线；「配送中」由派单自动维护，不能手动设");
        }
        Rider rider = require(riderId);

        if (status == Rider.STATUS_OFFLINE) {
            if (riderMapper.goOffline(riderId) != 1) {
                int holding = rider.getCurrentOrders() == null ? 0 : rider.getCurrentOrders();
                throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                        "「" + rider.getName() + "」手上还有 " + holding + " 单没送完，"
                                + "送完再下线；如果确实要停，先把这些单调给别人");
            }
            log.info("骑手下线 id={} name={}", riderId, rider.getName());
        } else {
            int holding = rider.getCurrentOrders() == null ? 0 : rider.getCurrentOrders();
            int target = holding > 0 ? Rider.STATUS_DELIVERING : Rider.STATUS_IDLE;
            riderMapper.updateStatus(riderId, target);
            log.info("骑手上线 id={} name={} 状态={}", riderId, rider.getName(), Rider.nameOf(target));
        }
        return toVO(riderMapper.selectById(riderId), riderMapper.countTodayDone(riderId));
    }

    /**
     * 删除骑手。
     *
     * <p><b>为什么有在手单就必须拒绝</b>：这条规则不是洁癖。删掉之后
     * {@code delivery_task.rider_id} 会指向一个逻辑删除的行，配送列表里
     * 「骑手名」查出来是空，顾客问「我的餐谁在送」谁也答不上来；
     * 而且这些单再也无法完成（完成时要给骑手加累计单数，加给谁？）。
     * 正确做法是：先把单送完或转派，再删。
     *
     * <p>判定查两处：{@code current_orders} 是计数器，{@code countActiveTasks}
     * 是任务的真实状态。<b>两个都查是刻意的</b> —— 计数器若因历史 bug 漂移过，
     * 只看计数会漏；只看任务则可能在派单事务刚提交、计数还没读到的瞬间放行。
     * 取「任一为真就拒绝」，宁可多拦一次。
     */
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long riderId) {
        Rider rider = require(riderId);
        int holding = rider.getCurrentOrders() == null ? 0 : rider.getCurrentOrders();
        int activeTasks = riderMapper.countActiveTasks(riderId);
        if (holding > 0 || activeTasks > 0) {
            int count = Math.max(holding, activeTasks);
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    "「" + rider.getName() + "」手上还有 " + count + " 单在配送中，不能删；"
                            + "先把这些单送完或转派给其他骑手，再删除");
        }
        // 逻辑删除：历史任务与统计仍指向这个人，只是不再出现在花名册里
        riderMapper.deleteById(riderId);
        log.info("删除骑手 id={} name={} phone={}", riderId, rider.getName(), rider.getPhone());
    }

    /**
     * 骑手排行榜（按今日完成单数降序）。
     *
     * <p>统计区间是「今天 00:00 到明天 00:00」。用字符串边界传给 SQL，
     * 与 {@code CURDATE()} 系列保持同一套日期口径；不传 {@code LocalDateTime}
     * 是为了避免 JDBC 时区解释差异（订单游标那处踩过：CI 上的 MySQL 跑 UTC）。
     *
     * <p>名次在这里算：完成单数 > 平均时长短 > 骑手 id 小，与 SQL 的 ORDER BY 完全一致。
     * 前端只负责显示 rank，不要再排一遍。
     */
    public List<RiderRankVO> rank() {
        LocalDate today = LocalDate.now();
        String start = today.toString();
        String end = today.plusDays(1).toString();
        List<Map<String, Object>> rows = deliveryTaskMapper.selectRank(start, end, 50);
        if (rows.isEmpty()) {
            return Collections.emptyList();
        }

        List<Long> riderIds = new ArrayList<>(rows.size());
        for (Map<String, Object> row : rows) {
            Object id = row.get("riderId");
            if (id instanceof Number) {
                riderIds.add(((Number) id).longValue());
            }
        }
        Map<Long, Rider> riders = new HashMap<>();
        if (!riderIds.isEmpty()) {
            for (Rider rider : riderMapper.selectBatchIds(riderIds)) {
                riders.put(rider.getId(), rider);
            }
        }

        List<RiderRankVO> result = new ArrayList<>(rows.size());
        int rank = 1;
        for (Map<String, Object> row : rows) {
            RiderRankVO vo = new RiderRankVO();
            vo.setRank(rank++);
            long riderId = ((Number) row.get("riderId")).longValue();
            vo.setRiderId(riderId);
            Rider rider = riders.get(riderId);
            if (rider == null) {
                // 骑手被删了但历史任务还在：保留这一行，名字给个可辨认的占位
                vo.setRiderName("已删除骑手#" + riderId);
            } else {
                vo.setRiderName(rider.getName());
                vo.setPhone(rider.getPhone());
                vo.setRating(rider.getRating());
            }
            vo.setDoneCount(toInt(row.get("doneCount")));
            vo.setAvgMinutes(toDecimal(row.get("avgMinutes"), 1));
            result.add(vo);
        }
        return result;
    }

    /** 骑手总数（不含已删除）。 */
    public int countAll() {
        Long count = riderMapper.selectCount(new LambdaQueryWrapper<Rider>());
        return count == null ? 0 : count.intValue();
    }

    /** 在线骑手数（空闲 + 配送中）。 */
    public int countOnline() {
        Long count = riderMapper.selectCount(new LambdaQueryWrapper<Rider>()
                .ne(Rider::getStatus, Rider.STATUS_OFFLINE));
        return count == null ? 0 : count.intValue();
    }

    /** 单条骑手详情；不存在时抛 404。 */
    public RiderVO detail(Long riderId) {
        return toVO(require(riderId), riderMapper.countTodayDone(riderId));
    }

    // ---------------- 内部 ----------------

    private Rider require(Long riderId) {
        Rider rider = riderId == null ? null : riderMapper.selectById(riderId);
        if (rider == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "骑手不存在或已删除，请刷新花名册");
        }
        return rider;
    }

    /**
     * 手机号冲突的统一提示。
     *
     * <p>已删除的骑手占用着手机号这件事必须说出来。否则用户看到「手机号重复」
     * 却在花名册里怎么也找不到那个人，只能去问开发 —— 提示的价值就是把这种
     * 需要查库才能知道的事实直接告诉操作人。
     */
    private String phoneConflictMessage(Rider existing, String phone) {
        boolean deleted = existing.getDeleted() != null && existing.getDeleted() == 1;
        if (deleted) {
            return "手机号 " + phone + " 属于已删除的骑手「" + existing.getName()
                    + "」，唯一索引仍占着这个号；请换一个手机号，或先恢复该骑手";
        }
        return "手机号 " + phone + " 已被骑手「" + existing.getName() + "」使用，"
                + "一名骑手只能有一个号；请核实是否重复录入";
    }

    private RiderVO toVO(Rider rider, int todayDone) {
        RiderVO vo = new RiderVO();
        vo.setId(rider.getId());
        vo.setName(rider.getName());
        vo.setPhone(rider.getPhone());
        vo.setStatus(rider.getStatus());
        vo.setStatusText(Rider.nameOf(rider.getStatus()));
        vo.setOnline(Rider.isOnline(rider.getStatus()));

        int current = rider.getCurrentOrders() == null ? 0 : rider.getCurrentOrders();
        vo.setCurrentOrders(current);
        // 剩余容量不出现负数：就算计数漂移到 7，也显示 0 而不是 -2
        vo.setRemainingCapacity(Math.max(0, Rider.MAX_LOAD - current));
        vo.setAssignable(Rider.isOnline(rider.getStatus()) && current < Rider.MAX_LOAD);

        vo.setTotalOrders(rider.getTotalOrders() == null ? 0 : rider.getTotalOrders());
        vo.setTodayDone(todayDone);
        vo.setRating(rider.getRating());
        return vo;
    }

    private int toInt(Object value) {
        return value instanceof Number ? ((Number) value).intValue() : 0;
    }

    /** AVG 结果可能是 BigDecimal / Double / null，统一收敛成保留指定位数的小数，null 原样返回。 */
    private BigDecimal toDecimal(Object value, int scale) {
        if (value == null) {
            return null;
        }
        BigDecimal decimal;
        if (value instanceof BigDecimal) {
            decimal = (BigDecimal) value;
        } else if (value instanceof Number) {
            decimal = BigDecimal.valueOf(((Number) value).doubleValue());
        } else {
            return null;
        }
        return decimal.setScale(scale, RoundingMode.HALF_UP);
    }
}
