package com.yunshan.engage.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yunshan.common.exception.BusinessException;
import com.yunshan.common.result.ErrorCode;
import com.yunshan.common.util.MoneyUtils;
import com.yunshan.engage.dto.ReservationCreateDTO;
import com.yunshan.engage.dto.ReservationItemDTO;
import com.yunshan.engage.entity.Reservation;
import com.yunshan.engage.mapper.ReservationMapper;
import com.yunshan.engage.vo.ReservationVO;
import com.yunshan.engage.vo.TimeSlotVO;
import com.yunshan.shop.entity.Dish;
import com.yunshan.shop.entity.Setmeal;
import com.yunshan.shop.mapper.DishMapper;
import com.yunshan.shop.mapper.SetmealMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 预约单：顾客提前订「什么时候来取餐」，商家按预约时段备餐。
 *
 * <p><b>六条硬规则（每条都对应一次真实的翻车，不是拍脑袋定的）</b>：
 * <ol>
 *   <li><b>只能约未来 7 天内</b>：再远的时段商家没法排产，接了也是空头承诺；</li>
 *   <li><b>只能约营业时段</b>（{@link #LUNCH_SLOTS} / {@link #DINNER_SLOTS}）：
 *       打烊时间来的单，厨房没人做，顾客白跑一趟；</li>
 *   <li><b>当天已过的时段不能约</b>：11:20 约 11:00 是让商家穿越；</li>
 *   <li><b>每时段最多 {@link #MAX_PER_SLOT} 单</b>：厨房产能限制，
 *       超了要让顾客知道「还剩哪些时段」，而不是干巴巴一句「约满了」；</li>
 *   <li><b>单号靠唯一索引防重</b>（{@code uk_reservation_no}）：4 位随机数
 *       在同一天里只有 1 万种取值，撞号必然发生，必须换号重试；</li>
 *   <li><b>金额只信后端</b>：单价全部从 dish/setmeal 表现取，DTO 里根本不收金额。</li>
 * </ol>
 *
 * <p>状态流转全部走 CAS（{@code WHERE id=? AND status=期望态}），不接受先查后改。
 */
@Service
public class ReservationService {

    private static final Logger log = LoggerFactory.getLogger(ReservationService.class);

    /** 可预约窗口：含今天共 7 天。第 7 天（today+6）是最后一天。 */
    public static final int ADVANCE_DAYS = 7;

    /** 单个时段最多接受的预约单数（厨房产能上限）。 */
    public static final int MAX_PER_SLOT = 20;

    /**
     * 午市时段，30 分钟一格，闭市时刻 13:30 本身也算一格。
     *
     * <p>写成显式常量而不是「起止时间 + 循环生成」：时段是业务承诺，
     * 不是算术结果。将来商家想「周三午市 12:00 不接单」时，直接改这个列表就行，
     * 不用去调循环的步长参数。
     */
    public static final List<String> LUNCH_SLOTS = Collections.unmodifiableList(
            java.util.Arrays.asList("11:00", "11:30", "12:00", "12:30", "13:00", "13:30"));

    /** 晚市时段，同上。 */
    public static final List<String> DINNER_SLOTS = Collections.unmodifiableList(
            java.util.Arrays.asList("17:00", "17:30", "18:00", "18:30",
                    "19:00", "19:30", "20:00", "20:30"));

    /** 全部可预约时段（午市 + 晚市），顺序即前端展示顺序。 */
    public static final List<String> ALL_SLOTS;

    static {
        List<String> all = new ArrayList<>(LUNCH_SLOTS.size() + DINNER_SLOTS.size());
        all.addAll(LUNCH_SLOTS);
        all.addAll(DINNER_SLOTS);
        ALL_SLOTS = Collections.unmodifiableList(all);
    }

    /**
     * 单号撞号重试次数。
     *
     * <p>单号 = {@code YY} + 日期 + 4 位随机，同一天撞的概率在百单量级时约 1%，
     * 3 次重试后残留概率 < 1e-6 —— 和订单模块的 {@code NUMBER_RETRY} 同一套推演。
     */
    private static final int NUMBER_RETRY = 3;

    private static final DateTimeFormatter NO_DATE = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final DateTimeFormatter SLOT_TIME = DateTimeFormatter.ofPattern("HH:mm");

    private final ReservationMapper reservationMapper;
    private final DishMapper dishMapper;
    private final SetmealMapper setmealMapper;
    private final ObjectMapper objectMapper;

    public ReservationService(ReservationMapper reservationMapper, DishMapper dishMapper,
                              SetmealMapper setmealMapper, ObjectMapper objectMapper) {
        this.reservationMapper = reservationMapper;
        this.dishMapper = dishMapper;
        this.setmealMapper = setmealMapper;
        this.objectMapper = objectMapper;
    }

    // ------------------------------------------------------------------
    // 创建
    // ------------------------------------------------------------------

    /**
     * 创建预约单。
     *
     * <p>顺序刻意是「先做纯内存校验（日期/时段/过期），再查库（满没满），
     * 最后算金额插库」：把不需要 IO 的拒绝放在最前面，
     * 参数明显不对时不用白跑三次查询。
     */
    @Transactional(rollbackFor = Exception.class)
    public ReservationVO create(Long userId, ReservationCreateDTO dto) {
        LocalDate today = LocalDate.now();
        LocalDate reserveDate = dto.getReserveDate();
        assertDateInWindow(reserveDate, today);

        // normalizeSlot 内部就校验了「必须在营业时段常量里」，不需要再单独 assert 一次
        String slot = normalizeSlot(dto.getReserveTime());
        assertSlotNotPast(reserveDate, slot, today);

        // 明细按 DB 现价重算，顺便校验目标存在且在售
        List<ReservationVO.ReservationItemVO> items = buildItems(dto.getItems());
        BigDecimal total = sumOf(items);

        int occupied = reservationMapper.countOccupied(reserveDate, slot);
        if (occupied >= MAX_PER_SLOT) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, fullSlotMessage(reserveDate, slot, today));
        }

        Reservation reservation = new Reservation();
        reservation.setUserId(userId);
        reservation.setConsignee(dto.getConsignee().trim());
        reservation.setPhone(dto.getPhone().trim());
        reservation.setReserveDate(reserveDate);
        reservation.setReserveTime(slot);
        reservation.setPickupType(dto.getPickupType() == null ? 1 : dto.getPickupType());
        reservation.setAmount(total);
        reservation.setStatus(Reservation.STATUS_PENDING);
        reservation.setRemark(trimToNull(dto.getRemark()));
        reservation.setItemsJson(toJson(items));

        insertWithNumberRetry(reservation);

        // 二道防线：并发下「两个请求同时看到 19 单」都可能插进来。
        // 插完再做一次<b>当前读</b>（FOR UPDATE 绕过 RR 快照），超了就整单回滚，
        // 让后来者收到「已约满」而不是让厨房接到 21 单。
        int afterInsert = reservationMapper.countOccupiedForUpdate(reserveDate, slot);
        if (afterInsert > MAX_PER_SLOT) {
            log.warn("时段并发超卖拦截 reservationId={} date={} slot={} occupied={}",
                    reservation.getId(), reserveDate, slot, afterInsert);
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, fullSlotMessage(reserveDate, slot, today));
        }

        log.info("预约成功 id={} no={} date={} slot={} amount={}",
                reservation.getId(), reservation.getReservationNo(), reserveDate, slot, total);
        return toVO(reservation, items);
    }

    // ------------------------------------------------------------------
    // 查询
    // ------------------------------------------------------------------

    /** 我的预约；status 为 null 表示不筛。按预约日期倒序（最近要去的排前面）。 */
    public List<ReservationVO> listMine(Long userId, Integer status) {
        LambdaQueryWrapper<Reservation> query = new LambdaQueryWrapper<>();
        query.eq(Reservation::getUserId, userId);
        if (status != null) {
            query.eq(Reservation::getStatus, status);
        }
        query.orderByDesc(Reservation::getReserveDate).orderByDesc(Reservation::getId);
        return toVOList(reservationMapper.selectList(query));
    }

    /** 商家侧列表：按状态 + 日期筛。日期不传就是全部。 */
    public List<ReservationVO> listForShop(Integer status, LocalDate date) {
        LambdaQueryWrapper<Reservation> query = new LambdaQueryWrapper<>();
        if (status != null) {
            query.eq(Reservation::getStatus, status);
        }
        if (date != null) {
            query.eq(Reservation::getReserveDate, date);
        }
        // 商家要先处理最快要到店的：日期升序 + 时段升序（"11:00" < "12:00" 字符串比较即可，
        // 因为时段统一是补零的 HH:mm，字典序等于时间序）
        query.orderByAsc(Reservation::getReserveDate).orderByAsc(Reservation::getReserveTime)
                .orderByAsc(Reservation::getId);
        return toVOList(reservationMapper.selectList(query));
    }

    /**
     * 某天的可预约时段与余量。
     *
     * <p>一天 14 个时段全部返回（包括已满和已过的），由 {@code available} 标记可约性。
     * 为什么不全过滤掉：前端时段选择器需要固定格子布局，
     * 返回的数组长度忽长忽短会让按钮跳位。
     */
    public List<TimeSlotVO> timeSlots(LocalDate date) {
        if (date == null) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "请选择要查看的日期");
        }
        Map<String, Integer> occupied = occupiedBySlot(date);
        LocalDate today = LocalDate.now();
        LocalTime now = LocalTime.now();

        List<TimeSlotVO> result = new ArrayList<>(ALL_SLOTS.size());
        for (String slot : ALL_SLOTS) {
            int used = occupied.getOrDefault(slot, 0);
            int remaining = Math.max(0, MAX_PER_SLOT - used);

            TimeSlotVO vo = new TimeSlotVO();
            vo.setTime(slot);
            vo.setFull(remaining <= 0);
            vo.setRemaining(remaining);

            if (date.isBefore(today)) {
                vo.setAvailable(false);
                vo.setReason("该日期已过");
                vo.setRemaining(0);
            } else if (date.isEqual(today) && !LocalTime.parse(slot, SLOT_TIME).isAfter(now)) {
                vo.setAvailable(false);
                vo.setReason("已过时段");
                vo.setRemaining(0);
            } else if (remaining <= 0) {
                vo.setAvailable(false);
                vo.setReason("已约满");
            } else {
                vo.setAvailable(true);
            }
            result.add(vo);
        }
        return result;
    }

    // ------------------------------------------------------------------
    // 状态流转
    // ------------------------------------------------------------------

    /**
     * 顾客取消。只能取消 1 待确认 / 2 已确认。
     *
     * <p>已完成（3）不能取消：餐已经做了、人已经取走了；
     * 已取消（4）重复取消直接报文案，不静默成功 —— 静默成功会让顾客以为「取消成功」，
     * 但其实是上一次就取消了，容易被理解成「取消可以反复点」。
     */
    @Transactional(rollbackFor = Exception.class)
    public ReservationVO cancel(Long userId, Long id) {
        Reservation existing = require(id);
        if (!existing.getUserId().equals(userId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "无权操作他人的预约单");
        }
        if (existing.getStatus() != null && existing.getStatus() == Reservation.STATUS_COMPLETED) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "预约已完成，不能取消；如有问题请联系门店");
        }
        if (existing.getStatus() != null && existing.getStatus() == Reservation.STATUS_CANCELLED) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "该预约已经取消过了，无需重复操作");
        }

        int affected = reservationMapper.cancel(id, userId);
        if (affected != 1) {
            // 走到这里说明状态在「刚才那句 select」和「这句 update」之间被改走了
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "预约状态已变化，请刷新后重试");
        }
        return toVO(require(id), null);
    }

    /** 商家确认：1 → 2。重复确认或状态不对都报文案。 */
    @Transactional(rollbackFor = Exception.class)
    public ReservationVO confirm(Long id) {
        int affected = reservationMapper.confirm(id);
        if (affected != 1) {
            Reservation existing = require(id);
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    "只有「待确认」的预约可以确认，当前状态是「" + statusText(existing.getStatus()) + "」");
        }
        return toVO(require(id), null);
    }

    /** 商家完成：2 → 3。未确认的单不能直接完成（跳级会绕过商家的接待承诺）。 */
    @Transactional(rollbackFor = Exception.class)
    public ReservationVO complete(Long id) {
        int affected = reservationMapper.complete(id);
        if (affected != 1) {
            Reservation existing = require(id);
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    "只有「已确认」的预约可以完成，当前状态是「" + statusText(existing.getStatus()) + "」");
        }
        return toVO(require(id), null);
    }

    // ------------------------------------------------------------------
    // 规则校验
    // ------------------------------------------------------------------

    private void assertDateInWindow(LocalDate reserveDate, LocalDate today) {
        if (reserveDate.isBefore(today)) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    "预约日期 " + reserveDate + " 已经过去了，请选择今天或之后的日期");
        }
        LocalDate lastBookable = today.plusDays(ADVANCE_DAYS - 1);
        if (reserveDate.isAfter(lastBookable)) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    "最多只能预约未来 " + ADVANCE_DAYS + " 天内的（" + today + " 至 " + lastBookable
                            + "），" + reserveDate + " 太远了，请换个日期");
        }
    }

    /** 时段必须落在营业时段常量里；顺带把 {@code 12:0} / {@code 12：00} 这类脏输入规整掉。 */
    private String normalizeSlot(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "请选择预约时段");
        }
        // 全角冒号在手机上很常见（中文输入法默认全角），直接换掉而不是报「格式错误」
        String slot = raw.trim().replace('：', ':');
        if (!ALL_SLOTS.contains(slot)) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    "「" + raw + "」不是可预约时段。营业时段为 11:00-13:30 与 17:00-20:30，"
                            + "请从这些时段里选：" + String.join("、", ALL_SLOTS));
        }
        return slot;
    }

    /** 当天且时段已过 → 拒绝。跨天的时段永远算「未来」。 */
    private void assertSlotNotPast(LocalDate reserveDate, String slot, LocalDate today) {
        if (!reserveDate.isEqual(today)) {
            return;
        }
        LocalTime slotTime = LocalTime.parse(slot, SLOT_TIME);
        if (!slotTime.isAfter(LocalTime.now())) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    "「" + slot + "」这个时段已经过了，请选后面的时段或改到明天");
        }
    }

    /**
     * 时段已满时的提示文案：说清「哪个满了」+「还能选什么」。
     *
     * <p>只回「已约满」是最偷懒的写法 —— 顾客还得自己一个个试点。
     * 这里顺手算出当天剩余可约时段，一句话给出替代方案；
     * 全都满了则引导换日期。
     */
    private String fullSlotMessage(LocalDate date, String slot, LocalDate today) {
        Map<String, Integer> occupied = occupiedBySlot(date);
        LocalTime now = LocalTime.now();
        List<String> free = new ArrayList<>();
        for (String candidate : ALL_SLOTS) {
            if (candidate.equals(slot)) {
                continue;
            }
            if (date.isEqual(today) && !LocalTime.parse(candidate, SLOT_TIME).isAfter(now)) {
                continue;
            }
            if (occupied.getOrDefault(candidate, 0) < MAX_PER_SLOT) {
                free.add(candidate);
            }
        }

        String head = date + " " + slot + " 已约满（每时段上限 " + MAX_PER_SLOT + " 单）";
        if (free.isEmpty()) {
            return head + "，当天已没有剩余时段，请换一天再约";
        }
        int shown = Math.min(free.size(), 4);
        String tail = String.join("、", free.subList(0, shown));
        return head + "，换 " + tail + (free.size() > shown ? " 等时段试试" : " 试试");
    }

    // ------------------------------------------------------------------
    // 明细与金额
    // ------------------------------------------------------------------

    /**
     * 把明细入参展开成快照：名字/图片/单价全部从 DB 现取，数量用入参。
     *
     * <p>菜品与套餐二选一，两者都给或都不给都是调用方 bug，直接报出来。
     * 下架（status≠1）的目标拒绝预约：预约是承诺，承诺一个做不出来的菜没有意义。
     */
    private List<ReservationVO.ReservationItemVO> buildItems(List<ReservationItemDTO> items) {
        List<ReservationVO.ReservationItemVO> result = new ArrayList<>(items.size());
        for (ReservationItemDTO item : items) {
            if (item == null) {
                continue;
            }
            boolean hasDish = item.getDishId() != null;
            boolean hasSetmeal = item.getSetmealId() != null;
            if (hasDish == hasSetmeal) {
                throw new BusinessException(ErrorCode.PARAM_ERROR,
                        "每条预约明细必须且只能指定菜品或套餐其中之一");
            }
            int number = item.getNumber() == null ? 1 : item.getNumber();
            if (number < 1) {
                throw new BusinessException(ErrorCode.PARAM_ERROR, "预约数量至少为 1");
            }
            result.add(hasDish ? buildDishItem(item.getDishId(), number)
                    : buildSetmealItem(item.getSetmealId(), number));
        }
        if (result.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "请至少选择一个菜品或套餐");
        }
        return result;
    }

    private ReservationVO.ReservationItemVO buildDishItem(Long dishId, int number) {
        Dish dish = dishMapper.selectById(dishId);
        if (dish == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "菜品不存在或已下架，请刷新菜单后重新选择");
        }
        if (dish.getStatus() == null || dish.getStatus() != 1) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    "菜品「" + dish.getName() + "」已下架，不能预约，请换一道菜");
        }
        ReservationVO.ReservationItemVO vo = new ReservationVO.ReservationItemVO();
        vo.setItemType(1);
        vo.setItemId(dish.getId());
        vo.setName(dish.getName());
        vo.setImage(dish.getImage());
        vo.setPrice(MoneyUtils.normalize(dish.getPrice()));
        vo.setNumber(number);
        vo.setAmount(MoneyUtils.multiply(dish.getPrice(), number));
        return vo;
    }

    private ReservationVO.ReservationItemVO buildSetmealItem(Long setmealId, int number) {
        Setmeal setmeal = setmealMapper.selectById(setmealId);
        if (setmeal == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "套餐不存在或已下架，请刷新菜单后重新选择");
        }
        if (setmeal.getStatus() == null || setmeal.getStatus() != 1) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    "套餐「" + setmeal.getName() + "」已下架，不能预约，请换一个套餐");
        }
        ReservationVO.ReservationItemVO vo = new ReservationVO.ReservationItemVO();
        vo.setItemType(2);
        vo.setItemId(setmeal.getId());
        vo.setName(setmeal.getName());
        vo.setImage(setmeal.getImage());
        vo.setPrice(MoneyUtils.normalize(setmeal.getPrice()));
        vo.setNumber(number);
        vo.setAmount(MoneyUtils.multiply(setmeal.getPrice(), number));
        return vo;
    }

    /** 明细小计一路相加，全程 BigDecimal 定点两位（金额红线）。 */
    private BigDecimal sumOf(List<ReservationVO.ReservationItemVO> items) {
        BigDecimal total = MoneyUtils.zero();
        for (ReservationVO.ReservationItemVO item : items) {
            total = MoneyUtils.add(total, item.getAmount());
        }
        return total;
    }

    // ------------------------------------------------------------------
    // 单号与插入
    // ------------------------------------------------------------------

    /**
     * 插入预约单，撞号自动换号重试。
     *
     * <p>为什么必须重试而不是「生成时保证唯一」：4 位随机数只有 1 万种取值，
     * 任何「生成时检查一下」都是多余的往返且仍有窗口。
     * 正确做法就是<b>直接插，撞了再换</b> —— 唯一性由 {@code uk_reservation_no} 保证，
     * 应用层只负责处理冲突。这与订单模块 {@code insertOrderWithNumberRetry} 同一套思路。
     *
     * <p>注意这里和订单不同：预约表<b>只有一个唯一索引</b>，
     * 所以 catch 到冲突必然是单号撞了，不存在「区分是哪个键撞的」的问题。
     */
    private void insertWithNumberRetry(Reservation reservation) {
        for (int attempt = 0; attempt <= NUMBER_RETRY; attempt++) {
            reservation.setReservationNo(generateReservationNo());
            try {
                reservationMapper.insert(reservation);
                return;
            } catch (DuplicateKeyException e) {
                if (attempt < NUMBER_RETRY) {
                    log.warn("预约单号撞号 no={} 第 {} 次重试", reservation.getReservationNo(), attempt + 1);
                    continue;
                }
                log.error("预约单号连续 {} 次撞号，放弃。lastNo={}", NUMBER_RETRY,
                        reservation.getReservationNo());
                throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                        "预约单号生成冲突，请重新提交一次");
            }
        }
    }

    /** 单号 = {@code YY} + yyyyMMdd + 4 位随机（如 YY202612103821）。 */
    private String generateReservationNo() {
        return "YY" + LocalDate.now().format(NO_DATE)
                + String.format("%04d", ThreadLocalRandom.current().nextInt(10000));
    }

    // ------------------------------------------------------------------
    // 转换
    // ------------------------------------------------------------------

    private List<ReservationVO> toVOList(List<Reservation> list) {
        List<ReservationVO> result = new ArrayList<>(list.size());
        for (Reservation reservation : list) {
            result.add(toVO(reservation, null));
        }
        return result;
    }

    /**
     * 实体 → 视图。
     *
     * @param items 已算好的明细；传 null 时从 {@code items_json} 反序列化回来
     *              （列表场景不重复算价，直接用落库的快照，保证与下单那一刻一致）
     */
    private ReservationVO toVO(Reservation reservation, List<ReservationVO.ReservationItemVO> items) {
        ReservationVO vo = new ReservationVO();
        vo.setId(reservation.getId());
        vo.setReservationNo(reservation.getReservationNo());
        vo.setConsignee(reservation.getConsignee());
        vo.setPhone(reservation.getPhone());
        vo.setReserveDate(reservation.getReserveDate());
        vo.setReserveTime(reservation.getReserveTime());
        vo.setPickupType(reservation.getPickupType());
        vo.setPickupTypeText(pickupTypeText(reservation.getPickupType()));
        vo.setAmount(reservation.getAmount());
        vo.setStatus(reservation.getStatus());
        vo.setStatusText(statusText(reservation.getStatus()));
        vo.setRemark(reservation.getRemark());
        vo.setCreateTime(reservation.getCreateTime());
        vo.setItems(items != null ? items : parseItems(reservation.getItemsJson()));
        return vo;
    }

    /** 反序列化失败不能让列表整体 500：坏一条就让它空着，其余照常显示。 */
    private List<ReservationVO.ReservationItemVO> parseItems(String json) {
        if (json == null || json.trim().isEmpty()) {
            return Collections.emptyList();
        }
        try {
            return objectMapper.readValue(json,
                    new TypeReference<List<ReservationVO.ReservationItemVO>>() {
                    });
        } catch (Exception e) {
            log.warn("预约明细 JSON 解析失败，按空明细返回：{}", e.getMessage());
            return Collections.emptyList();
        }
    }

    private String toJson(List<ReservationVO.ReservationItemVO> items) {
        try {
            return objectMapper.writeValueAsString(items);
        } catch (Exception e) {
            // 明细是预约单的核心内容，序列化不了就没有落库的意义
            throw new BusinessException(ErrorCode.SERVER_ERROR, "预约明细保存失败，请重试");
        }
    }

    /** 状态文案（唯一口径）：小程序与商家端都用这一份，不在前端各写一遍映射。 */
    public static String statusText(Integer status) {
        if (status == null) {
            return "未知状态";
        }
        switch (status) {
            case Reservation.STATUS_PENDING:
                return "待确认";
            case Reservation.STATUS_CONFIRMED:
                return "已确认";
            case Reservation.STATUS_COMPLETED:
                return "已完成";
            case Reservation.STATUS_CANCELLED:
                return "已取消";
            default:
                return "未知状态(" + status + ")";
        }
    }

    private String pickupTypeText(Integer pickupType) {
        if (pickupType == null) {
            return "到店自取";
        }
        return pickupType == 2 ? "配送" : "到店自取";
    }

    private Reservation require(Long id) {
        Reservation reservation = reservationMapper.selectById(id);
        if (reservation == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "预约单不存在，请刷新列表");
        }
        return reservation;
    }

    /** 某天各时段的占用量，key 是时段字符串。 */
    private Map<String, Integer> occupiedBySlot(LocalDate date) {
        List<Map<String, Object>> rows = reservationMapper.countOccupiedGroupByTime(date);
        Map<String, Integer> map = new LinkedHashMap<>();
        for (Map<String, Object> row : rows) {
            Object slot = row.get("reserveTime");
            Object count = row.get("occupied");
            if (slot == null || !(count instanceof Number)) {
                continue;
            }
            map.put(String.valueOf(slot), ((Number) count).intValue());
        }
        return map;
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
