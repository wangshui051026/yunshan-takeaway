package com.yunshan.stock.service;

import com.yunshan.common.exception.BusinessException;
import com.yunshan.common.result.ErrorCode;
import com.yunshan.shop.entity.Dish;
import com.yunshan.shop.mapper.DishMapper;
import com.yunshan.stock.dto.StockItem;
import com.yunshan.stock.entity.DishStock;
import com.yunshan.stock.entity.StockSoldoutRecord;
import com.yunshan.stock.mapper.DishStockMapper;
import com.yunshan.stock.mapper.DishStockRow;
import com.yunshan.stock.mapper.SoldoutRecordRow;
import com.yunshan.stock.mapper.StockOverviewRow;
import com.yunshan.stock.mapper.StockSoldoutRecordMapper;
import com.yunshan.stock.vo.DishStockVO;
import com.yunshan.stock.vo.SoldoutRecordVO;
import com.yunshan.stock.vo.StockOverviewVO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 菜品库存与沽清（核心服务）。
 *
 * <p><b>一句话</b>：管「今天这道菜还能卖几份」，以及「卖不了的时候顾客能不能看到、商家能不能查到谁关的」。
 *
 * <p><b>三条贯穿全类的设计决定</b>：
 * <ol>
 *   <li><b>库存数字只走原子 SQL</b>。所有对 {@code sold_count} 的改动都是
 *       {@code UPDATE ... SET sold_count = sold_count ± n WHERE <条件>}，
 *       没有一处「查出来改完再存回去」。原因是超卖不可回滚——顾客已经付钱的订单
 *       不能因为库存算错就取消，只能赔。SQL 条件更新是唯一的正确姿势。</li>
 *   <li><b>「剩余」永不落库</b>，永远现算 {@code totalStock - soldCount}。
 *       多存一个「剩余」列就多一个能和另外两列对不上的字段。</li>
 *   <li><b>不限量用 {@code totalStock = 0} 表示</b>，不用 null 或负数。
 *       0 是「商家不想管这道菜的份数」，绝大多数菜品是这种状态；
 *       限量是例外而不是默认，所以默认值选 0 而不是 100，避免给普通菜品
 *       套上一个假的「剩 100 份」。<b>注意</b>：{@code getOrInit} 的初始化默认值是 0（不限量），
 *       而商家在页面上主动设置时才写具体数字。</li>
 * </ol>
 *
 * <p><b>购物车清理为什么在沽清里做</b>：沽清后顾客下不了单，购物车里那道菜永远结算不了。
 * 留着它，顾客每次进购物车都看到一条点不掉的菜，只能自己删——这是把系统的状态变化
 * 变成用户的清理工作。删掉是唯一不恶心人的做法。（订单里已下单的明细不动，
 * 那些是已成立的合同，要退得走退款流程。）
 *
 * <p><b>套餐不占菜品库存</b>：见 {@link StockItem} 的说明。这条决定影响了
 * {@link #deductForOrder} 的入参设计，不是遗漏。
 */
@Service
public class DishStockService {

    private static final Logger log = LoggerFactory.getLogger(DishStockService.class);

    /** 不限量的约定值：{@code total_stock = 0} 表示今天卖多少算多少。 */
    public static final int UNLIMITED = 0;

    /** 新菜品第一天的默认总量：0（不限量）。理由见类注释第 3 条。 */
    public static final int DEFAULT_TOTAL_STOCK = UNLIMITED;

    /** 低库存预警默认阈值：剩余少于 5 份就提醒补货。 */
    public static final int DEFAULT_LOW_STOCK_THRESHOLD = 5;

    /** 批量查询上限：菜单页一次最多带 100 道菜，再多应该分页而不是塞一个超长 IN。 */
    public static final int MAX_BATCH_SIZE = 100;

    /** 归档保留天数：30 天足够覆盖「上周那天下雨卖得少」这类回溯。 */
    public static final int ARCHIVE_KEEP_DAYS = 30;

    private final DishStockMapper dishStockMapper;
    private final StockSoldoutRecordMapper soldoutRecordMapper;
    private final DishMapper dishMapper;

    public DishStockService(DishStockMapper dishStockMapper,
                            StockSoldoutRecordMapper soldoutRecordMapper,
                            DishMapper dishMapper) {
        this.dishStockMapper = dishStockMapper;
        this.soldoutRecordMapper = soldoutRecordMapper;
        this.dishMapper = dishMapper;
    }

    // ==================================================================
    // 读取
    // ==================================================================

    /**
     * 拿某道菜某天的库存记录，没有就初始化一条。
     *
     * <p><b>为什么需要「拿到就拿、没有就建」</b>：菜是商家随时加的，库存不可能在
     * 菜品创建时就补齐未来所有日期。第一次被访问（商家打开库存页、顾客下单）时才建行，
     * 是唯一不会遗漏的做法。
     *
     * <p><b>并发安全靠唯一索引，不靠先查后插</b>：直接 insert，撞
     * {@code uk_stock_dish_date} 再回读。反过来的写法（先 select 判空再 insert）
     * 在并发下有两个请求都判到「没有」的窗口，第二个会撞索引报错——等于把并发问题
     * 从「静默超卖」变成「偶发 500」，一样是 bug。
     *
     * @param dishId 菜品 id
     * @param date   库存日期（null 表示今天）
     * @return 一定非空的库存记录
     */
    public DishStock getOrInit(Long dishId, LocalDate date) {
        if (dishId == null) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "请指定菜品");
        }
        LocalDate day = date == null ? LocalDate.now() : date;

        DishStock existing = dishStockMapper.selectOneByDishAndDate(dishId, day);
        if (existing != null) {
            return existing;
        }

        DishStock fresh = new DishStock();
        fresh.setDishId(dishId);
        fresh.setStockDate(day);
        fresh.setTotalStock(DEFAULT_TOTAL_STOCK);
        fresh.setSoldCount(0);
        fresh.setSoldout(0);
        try {
            dishStockMapper.insert(fresh);
            log.debug("初始化库存 dishId={} date={} total={}（0 表示不限量）", dishId, day, DEFAULT_TOTAL_STOCK);
            return fresh;
        } catch (DuplicateKeyException e) {
            // 并发下另一个请求刚插进去。
            //
            // 这里有个陷阱必须说明：本方法多半运行在调用方的事务里（setStock /
            // soldout / deductForOrder 都是 @Transactional），而 MySQL 默认是
            // REPEATABLE READ——事务的读快照在第一次 SELECT 时就固定了。
            // 如果直接回读，很可能读到的还是「没有这行」的旧快照，返回 null，
            // 调用方就会把「并发初始化」误判成「数据异常」。
            //
            // 所以回读只是锦上添花，读不到就返回内存里的 fresh：
            // 这一行的内容是完全确定的（total=0 / sold=0 / soldout=0），
            // 并发插入的那一行与它逐字段相同，唯一缺的只是自增 id。
            // 本模块所有用到返回值的调用方都只读 totalStock / soldCount / soldout，
            // 没有一个依赖 id，所以返回 fresh 是安全的。
            DishStock raced = dishStockMapper.selectOneByDishAndDate(dishId, day);
            return raced != null ? raced : fresh;
        }
    }

    /**
     * 某天所有菜品的库存列表（商家端库存页）。
     *
     * <p>从 {@code dish} 出发 LEFT JOIN，所以<b>没设置过库存的菜也会出现</b>，
     * 此时 {@code totalStock} 给 0（不限量）、{@code soldCount} 给 0。
     * 让商家看到「这道菜今天还没管过」比让它从列表里消失有用得多。
     */
    public List<DishStockVO> listByDate(LocalDate date) {
        LocalDate day = date == null ? LocalDate.now() : date;
        List<DishStockRow> rows = dishStockMapper.listRowsByDate(day);
        List<DishStockVO> result = new ArrayList<>(rows.size());
        for (DishStockRow row : rows) {
            result.add(toVO(row, day));
        }
        return result;
    }

    /** 库存总览（商家端顶部数字卡片）。 */
    public StockOverviewVO overview(LocalDate date) {
        return overview(date, DEFAULT_LOW_STOCK_THRESHOLD);
    }

    /** 库存总览，可指定低库存阈值（不同店的备货节奏差别很大，阈值不该写死）。 */
    public StockOverviewVO overview(LocalDate date, int threshold) {
        LocalDate day = date == null ? LocalDate.now() : date;
        int safeThreshold = threshold <= 0 ? DEFAULT_LOW_STOCK_THRESHOLD : threshold;
        StockOverviewRow row = dishStockMapper.selectOverview(day, safeThreshold);

        StockOverviewVO vo = new StockOverviewVO();
        vo.setStockDate(day);
        // 聚合 SQL 在零行时 COUNT 返回 0 而不是 null，但仍兜一层：Map 式结果是 null 的历史教训太多
        vo.setOnSaleCount(row == null || row.getOnSaleCount() == null ? 0 : row.getOnSaleCount());
        vo.setSoldoutCount(row == null || row.getSoldoutCount() == null ? 0 : row.getSoldoutCount());
        vo.setLowStockCount(row == null || row.getLowStockCount() == null ? 0 : row.getLowStockCount());
        vo.setTotalSold(row == null || row.getTotalSold() == null ? 0 : row.getTotalSold());
        vo.setLowStockThreshold(safeThreshold);
        return vo;
    }

    /**
     * 低库存预警：剩余少于 {@code threshold} 份的在售菜品。
     *
     * <p>{@code threshold} 是<b>「剩余少于多少」而不是「剩余小于等于多少」</b>：
     * 传 5 表示剩 4 份及以下才预警，剩 5 份还算安全。
     * 边界定在开区间是刻意的——商家说「剩 5 份提醒我」时，他脑子里的画面是
     * 「剩 5 份还挺够的」，提前一天提醒只会让预警失去可信度。
     */
    public List<DishStockVO> lowStockList(LocalDate date, int threshold) {
        LocalDate day = date == null ? LocalDate.now() : date;
        int safeThreshold = threshold <= 0 ? DEFAULT_LOW_STOCK_THRESHOLD : threshold;
        List<DishStockRow> rows = dishStockMapper.listLowStock(day, safeThreshold);
        List<DishStockVO> result = new ArrayList<>(rows.size());
        for (DishStockRow row : rows) {
            result.add(toVO(row, day));
        }
        return result;
    }

    /**
     * 单道菜今日剩余（顾客端点餐页「仅剩 N 份」）。
     *
     * <p>当天还没有库存行时<b>返回不限量</b>而不是报错：菜是新的、商家没管过库存，
     * 顾客当然应该能点。为此建一条库存行也是可以的，但顾客端是读接口，
     * 读接口不应该有写副作用——所以这里只查不建，缺行按不限量算。
     */
    public DishStockVO detail(Long dishId, LocalDate date) {
        if (dishId == null) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "请指定菜品");
        }
        LocalDate day = date == null ? LocalDate.now() : date;
        Dish dish = dishMapper.selectById(dishId);
        if (dish == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "菜品不存在或已下架，请刷新菜单");
        }
        DishStock stock = dishStockMapper.selectOneByDishAndDate(dishId, day);
        if (stock == null) {
            return emptyVO(dish, day);
        }
        DishStockRow row = new DishStockRow();
        row.setStockId(stock.getId());
        row.setDishId(dish.getId());
        row.setDishName(dish.getName());
        row.setDishStatus(dish.getStatus());
        row.setPrice(dish.getPrice());
        row.setTotalStock(stock.getTotalStock());
        row.setSoldCount(stock.getSoldCount());
        row.setSoldout(stock.getSoldout());
        return toVO(row, day);
    }

    /**
     * 批量查多道菜今日库存（菜单页一次拿全）。
     *
     * <p>{@code dishIds} 为空直接返回空 Map，不抛错：菜单页可能一个菜都没有（新店），
     * 那不是错误。
     *
     * <p>去重 + 限长：每个 id 都要展开成一个占位符，一万个 id 会拼出一万参数的 SQL。
     * 超长直接拒绝而不是静默截断——静默截断会让部分菜品显示成「不限量」，比报错更糟。
     */
    public Map<Long, DishStockVO> batch(List<Long> dishIds, LocalDate date) {
        if (dishIds == null || dishIds.isEmpty()) {
            return Collections.emptyMap();
        }
        Set<Long> unique = new LinkedHashSet<>();
        for (Long id : dishIds) {
            if (id != null) {
                unique.add(id);
            }
        }
        if (unique.isEmpty()) {
            return Collections.emptyMap();
        }
        if (unique.size() > MAX_BATCH_SIZE) {
            throw new BusinessException(ErrorCode.PARAM_ERROR,
                    "一次最多查询 " + MAX_BATCH_SIZE + " 道菜的库存，请分批查询");
        }

        LocalDate day = date == null ? LocalDate.now() : date;
        List<DishStock> stocks = dishStockMapper.selectByDishIds(new ArrayList<>(unique), day);

        // 只查一次菜品（拿到名字与上架状态），避免每道菜一次 selectById
        List<Dish> dishes = dishMapper.selectBatchIds(unique);
        Map<Long, Dish> dishMap = new LinkedHashMap<>();
        for (Dish dish : dishes) {
            dishMap.put(dish.getId(), dish);
        }
        Map<Long, DishStock> stockMap = new LinkedHashMap<>();
        for (DishStock stock : stocks) {
            stockMap.put(stock.getDishId(), stock);
        }

        Map<Long, DishStockVO> result = new LinkedHashMap<>();
        for (Long id : unique) {
            Dish dish = dishMap.get(id);
            if (dish == null) {
                // 菜品不存在（或已逻辑删除）：跳过，不编一条假数据糊弄前端
                continue;
            }
            DishStock stock = stockMap.get(id);
            if (stock == null) {
                result.put(id, emptyVO(dish, day));
                continue;
            }
            DishStockRow row = new DishStockRow();
            row.setStockId(stock.getId());
            row.setDishId(dish.getId());
            row.setDishName(dish.getName());
            row.setDishStatus(dish.getStatus());
            row.setPrice(dish.getPrice());
            row.setTotalStock(stock.getTotalStock());
            row.setSoldCount(stock.getSoldCount());
            row.setSoldout(stock.getSoldout());
            result.put(id, toVO(row, day));
        }
        return result;
    }

    // ==================================================================
    // 商家写操作
    // ==================================================================

    /**
     * 设置当日总量。
     *
     * <p><b>硬规则：总量不能小于已售数</b>。已经卖出去 20 份了，把总量改成 10，
     * 「剩余」就变成 -10，页面显示负数，顾客端还会算出「仅剩 -10 份」。
     * 要减少总量的正确做法是「沽清」或等明天，不是把已发生的事实改小。
     *
     * <p>校验放在原子 SQL 里（见 {@code setTotalStock}），Java 侧先查一次只是为了
     * 给出能看懂的提示文案（「已售 20 份，总量不能小于 20」），不是判定依据。
     * 这句话很重要：判定依据必须是影响行数，否则又退回读-改-写了。
     *
     * @return 设置后的库存视图
     */
    @Transactional(rollbackFor = Exception.class)
    public DishStockVO setStock(Long dishId, LocalDate date, int totalStock) {
        if (totalStock < 0) {
            throw new BusinessException(ErrorCode.PARAM_ERROR,
                    "库存总量不能为负数；想表示不限量请填 0");
        }
        LocalDate day = date == null ? LocalDate.now() : date;
        requireDish(dishId);
        getOrInit(dishId, day);

        int affected = dishStockMapper.setTotalStock(dishId, day, totalStock);
        if (affected != 1) {
            // 影响行数为 0 只有一种可能：新总量小于已售数（记录已由 getOrInit 保证存在）
            DishStock current = dishStockMapper.selectOneByDishAndDate(dishId, day);
            int sold = current == null || current.getSoldCount() == null ? 0 : current.getSoldCount();
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    "已售出 " + sold + " 份，库存总量不能小于已售数；"
                            + "要停止售卖请用「沽清」，想把剩余改小请改为 " + sold + " 或更大");
        }
        log.info("设置库存 dishId={} date={} total={}（0 表示不限量）", dishId, day, totalStock);
        return detail(dishId, day);
    }

    /**
     * 手动沽清：CAS 改标记 → 写记录 → 清购物车。
     *
     * <p><b>三步的顺序与为什么</b>：
     * <ol>
     *   <li><b>先 CAS 改 {@code soldout=1}</b>。放第一步是因为它是「谁赢了」的判定点：
     *       影响行数 1 的那个请求才继续往下写记录、清购物车。并发十个请求，
     *       只有一个能拿到 1，其余拿到 0 直接返回——这就是「并发沽清只生效一次」。</li>
     *   <li><b>再写沽清记录</b>。必须在 CAS 成功之后：先写记录再改标记，
     *       并发下会写出十条记录而只有一条真正生效，商家端一片重复。</li>
     *   <li><b>最后清购物车</b>。它是对顾客的可见变更，放在确认沽清生效之后做，
     *       避免「购物车清了但沽清没成功」这种顾客无端丢菜的情况。</li>
     * </ol>
     *
     * <p>整个方法一个事务：三步要么都成，要么都不成。少一样都会留下不一致状态
     * （沽清了但购物车还在 / 购物车清了但没沽清 / 沽清了但没记录，事后无法追溯）。
     *
     * <p>已经是沽清状态时不抛错，返回当前状态：商家连点两次「沽清」不该看到红色报错，
     * 他要的结果（这道菜不能卖）已经达成了。这是幂等语义，不是「忽略错误」。
     */
    @Transactional(rollbackFor = Exception.class)
    public DishStockVO soldout(Long dishId, LocalDate date, String reason, Long operatorId) {
        LocalDate day = date == null ? LocalDate.now() : date;
        requireDish(dishId);
        getOrInit(dishId, day);

        int affected = dishStockMapper.setSoldout(dishId, day, 1);
        if (affected != 1) {
            // 已经是沽清状态（或并发中别人先赢了）：不再写记录、不再清购物车
            log.info("重复沽清，忽略 dishId={} date={} operator={}", dishId, day, operatorId);
            return detail(dishId, day);
        }

        StockSoldoutRecord record = new StockSoldoutRecord();
        record.setDishId(dishId);
        record.setStockDate(day);
        record.setAction(StockSoldoutRecord.ACTION_SOLDOUT);
        record.setOperatorId(operatorId);
        record.setReason(trimToNull(reason));
        soldoutRecordMapper.insert(record);

        int cleared = dishStockMapper.clearCartByDish(dishId);
        log.info("沽清 dishId={} date={} operator={} reason={} 清理购物车 {} 行",
                dishId, day, operatorId, record.getReason(), cleared);
        return detail(dishId, day);
    }

    /**
     * 恢复售卖：CAS 改标记 → 写记录。
     *
     * <p>恢复<b>不清理购物车</b>（没什么可清的，那道菜刚恢复销售）。
     * 也不重置已售数：今天卖掉的 30 份仍然是事实，恢复只是允许继续卖。
     *
     * <p>已经是可售状态时同样幂等返回。
     */
    @Transactional(rollbackFor = Exception.class)
    public DishStockVO restore(Long dishId, LocalDate date, Long operatorId) {
        LocalDate day = date == null ? LocalDate.now() : date;
        requireDish(dishId);
        getOrInit(dishId, day);

        int affected = dishStockMapper.setSoldout(dishId, day, 0);
        if (affected != 1) {
            log.info("重复恢复，忽略 dishId={} date={} operator={}", dishId, day, operatorId);
            return detail(dishId, day);
        }

        StockSoldoutRecord record = new StockSoldoutRecord();
        record.setDishId(dishId);
        record.setStockDate(day);
        record.setAction(StockSoldoutRecord.ACTION_RESTORE);
        record.setOperatorId(operatorId);
        // 恢复不需要理由，写了也忽略：理由字段只在沽清时有解释力
        record.setReason(null);
        soldoutRecordMapper.insert(record);

        log.info("恢复售卖 dishId={} date={} operator={}", dishId, day, operatorId);
        return detail(dishId, day);
    }

    /**
     * 沽清记录列表（商家端回看「今天关了哪些菜、谁关的」）。
     *
     * <p>不带分页：一天之内的操作条数天然有限（几十条顶天）。
     * 真要跨天查历史，那是报表的需求，不该让这个接口长成通用的记录查询。
     */
    public List<SoldoutRecordVO> soldoutRecords(LocalDate date) {
        LocalDate day = date == null ? LocalDate.now() : date;
        List<SoldoutRecordRow> rows = dishStockMapper.listSoldoutRecords(day);
        List<SoldoutRecordVO> result = new ArrayList<>(rows.size());
        for (SoldoutRecordRow row : rows) {
            SoldoutRecordVO vo = new SoldoutRecordVO();
            vo.setId(row.getId());
            vo.setDishId(row.getDishId());
            vo.setDishName(row.getDishName());
            vo.setStockDate(row.getStockDate());
            vo.setAction(row.getAction());
            vo.setActionText(actionText(row.getAction()));
            vo.setOperatorId(row.getOperatorId());
            vo.setOperatorName(row.getOperatorName());
            vo.setReason(row.getReason());
            vo.setCreateTime(row.getCreateTime());
            result.add(vo);
        }
        return result;
    }

    // ==================================================================
    // 下单扣减 / 取消回滚
    // ==================================================================

    /**
     * 检查库存够不够，不够就抛「XX 今日仅剩 N 份」。
     *
     * <p><b>这个方法是「预告」不是「保证」</b>：它和真正扣减之间必然有时间差，
     * 检查通过不代表下单一定成功。真正保证不超卖的永远是
     * {@link #deductForOrder} 里的条件更新。这里的价值只有一个：
     * 在扣减之前给出<b>能说清原因</b>的提示，而不是等扣减失败再猜是哪个菜不够。
     *
     * <p>所以下单链路的正确顺序是：先 checkAvailable（拿好看的错误文案），
     * 再 deductForOrder（真正扣）。<b>不要</b>以为有了 check 就可以省掉扣减时的条件判断。
     *
     * <p>表现为不限量（{@code totalStock = 0}）或当天没有库存行时一律放行。
     */
    public void checkAvailable(Long dishId, int qty, LocalDate date) {
        if (dishId == null || qty <= 0) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "菜品与数量必须有效");
        }
        LocalDate day = date == null ? LocalDate.now() : date;
        DishStock stock = dishStockMapper.selectOneByDishAndDate(dishId, day);
        if (stock == null) {
            // 没设过库存 = 不限量，可以卖
            return;
        }
        String name = dishName(dishId);

        if (isManualSoldout(stock)) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    name + " 今日已沽清，换一道菜吧");
        }
        if (isUnlimited(stock)) {
            return;
        }
        int remain = remainOf(stock);
        if (remain < qty) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    remain <= 0
                            ? name + " 今日已售完，明天再来吧"
                            : name + " 今日仅剩 " + remain + " 份，请减少数量");
        }
    }

    /**
     * 下单扣减库存：<b>全部明细一次性校验 + 扣减，任一项不够就整体失败</b>。
     *
     * <p><b>为什么必须整体成功或整体失败</b>：
     * 顾客点了「红烧肉 ×1 + 排骨 ×2」，排骨卖完了。如果红烧肉先扣成功、排骨失败，
     * 结果就是红烧肉的库存被扣掉一份，但订单没下成——这份库存凭空蒸发，
     * 别人想买也买不到。多扣的库存没人对账、没人发现，只会表现为
     * 「明明没卖几单却说卖完了」。所以要 {@code @Transactional}，任一步失败全部回滚。
     *
     * <p><b>为什么失败时还要逐个再查一遍</b>：抛错前想知道「到底哪个菜不够、还剩几份」，
     * 用户看到的必须是「排骨 今日仅剩 1 份，请减少数量」，而不是「库存不足」。
     * 这次补充查询只在失败路径上发生，正常下单零额外开销。
     *
     * <p><b>重复菜品要先合并</b>：明细里出现两行同一道菜（不同口味），
     * 分开各扣 qty 会让「加上限判断」各自通过，而合起来超了总量。
     * 合并成一道菜一次性扣 {@code qty1+qty2}，才是正确的判定。
     *
     * <p>返回已扣减的明细（合并后），调用方在取消/退款时可原样传回
     * {@link #restoreForOrder}。返回它而不是让调用方自己记，是因为合并逻辑在这里，
     * 调用方重算一遍容易漏。
     */
    @Transactional(rollbackFor = Exception.class)
    public List<StockItem> deductForOrder(List<StockItem> items) {
        return deductForOrder(items, LocalDate.now());
    }

    /**
     * 下单扣减库存（可指定日期，测试与补单场景用）。
     *
     * <p>{@code 不限量}的菜品也走一次 {@code increaseSold}，好让「今日已售 N 份」
     * 这个数字对不限量的菜同样准确——商家看不到剩余，但看得到卖了多少。
     * 一旦当天中途把不限量改成限量，已售数就是正确的起点。
     */
    @Transactional(rollbackFor = Exception.class)
    public List<StockItem> deductForOrder(List<StockItem> items, LocalDate date) {
        List<StockItem> merged = normalize(items);
        if (merged.isEmpty()) {
            return Collections.emptyList();
        }
        LocalDate day = date == null ? LocalDate.now() : date;

        // 先批量确认库存行都存在（一次 SELECT 取代每菜一次），
        // 只对确实缺失的做初始化。
        //
        // 为什么值得改：W14 接线后这个方法的调用频率从「偶尔」变成「每单一次」。
        // 原来每题一道菜就查一次 + 可能插一次，320 并发下单时事务明显变长，
        // 直接后果是并发下单成功率从 100% 掉到 50%（OrderNumberUniqueTest 实测）。
        // 批量预检把这个环节从 N 次往返压到 1 次。
        ensureRowsExist(merged, day);

        for (StockItem item : merged) {
            int affected = increaseSoldWithRetry(item, day);
            if (affected != 1) {
                // 失败原因只有两种：已沽清 / 数量不够。补查一次给出准确文案，然后整体回滚
                throw inventoryShortage(item, day);
            }
        }
        return merged;
    }

    /**
     * 批量确保这些菜当天都有库存行。
     *
     * <p>一次查询把已有的行取回来，只给缺的插。相比「每道菜查一次再判」
     * 省掉了 N-1 次往库跑；在 320 并发的场景里这直接决定了事务能不能在
     * 合理时间内结束。
     *
     * <p>插入撞唯一索引不报错：说明另一个线程刚建了同样的行，
     * 那正是我们想要的结果（行存在）。
     */
    private void ensureRowsExist(List<StockItem> items, LocalDate day) {
        if (items.isEmpty()) {
            return;
        }
        List<Long> dishIds = new ArrayList<>(items.size());
        for (StockItem item : items) {
            dishIds.add(item.getDishId());
        }
        java.util.Set<Long> existing = new java.util.HashSet<>();
        try {
            List<DishStock> rows = dishStockMapper.selectByDishIds(dishIds, day);
            if (rows != null) {
                for (DishStock row : rows) {
                    existing.add(row.getDishId());
                }
            }
        } catch (Exception e) {
            // 批量查失败就退回逐个查，不让优化本身成为新的故障点
            log.warn("批量查询库存行失败，退回逐个检查: {}", e.getMessage());
            for (StockItem item : items) {
                getOrInit(item.getDishId(), day);
            }
            return;
        }

        for (StockItem item : items) {
            if (existing.contains(item.getDishId())) {
                continue;
            }
            try {
                DishStock fresh = new DishStock();
                fresh.setDishId(item.getDishId());
                fresh.setStockDate(day);
                fresh.setTotalStock(DEFAULT_TOTAL_STOCK);
                fresh.setSoldCount(0);
                fresh.setSoldout(0);
                dishStockMapper.insert(fresh);
            } catch (DuplicateKeyException e) {
                // 并发下别人刚建了，正是我们要的结果
                log.debug("库存行已被并发创建 dishId={} date={}", item.getDishId(), day);
            }
        }
    }

    /**
     * 扣减库存，遇到死锁自动重试。
     *
     * <p><b>为什么必须重试</b>：这是 W14 把库存接进下单流程后暴露的真实缺陷。
     * 320 单并发（{@code OrderNumberUniqueTest}）时有 8 单失败，日志里是
     * {@code Deadlock found when trying to get lock} —— 所有请求都在更新
     * <b>同一道菜</b>的同一行，MySQL 的间隙锁/行锁互相等待，检测到环路后
     * 杀掉其中一个事务。
     *
     * <p>死锁不是「库存不够」，也不是「数据坏了」，它是一个
     * <b>可重试的临时失败</b>：被杀掉的事务什么都没改，重来一次通常就过了。
     * 把这种情况直接报成「库存扣减失败，请联系商家」对顾客是误导 ——
     * 菜还有 100 份，只是那一毫秒撞车了。
     *
     * <p>重试 3 次、间隔递增（10/20/40ms）：死锁的解决靠「让其中一方稍等」，
     * 立刻重试大概率再撞，所以间隔要退避。
     */
    private int increaseSoldWithRetry(StockItem item, LocalDate day) {
        int attempts = 3;
        for (int attempt = 1; attempt <= attempts; attempt++) {
            try {
                return dishStockMapper.increaseSold(item.getDishId(), day, item.getQty());
            } catch (org.springframework.dao.DeadlockLoserDataAccessException
                     | org.springframework.dao.CannotAcquireLockException e) {
                if (attempt == attempts) {
                    log.error("扣减库存死锁重试耗尽 dishId={} qty={} date={}",
                            item.getDishId(), item.getQty(), day, e);
                    throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                            "下单的人有点多，请再点一次提交");
                }
                log.warn("扣减库存死锁，{}ms 后重试（第 {} 次）dishId={}",
                        attempt * 10L, attempt, item.getDishId());
                sleepQuietly(attempt * 10L);
            } catch (Exception e) {
                // 非死锁的异常（连接断了、表不存在）不该重试，直接暴露
                log.error("扣减库存异常 dishId={} qty={} date={}", item.getDishId(), item.getQty(), day, e);
                throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                        "库存扣减失败，请稍后重试或联系商家");
            }
        }
        // 循环必然在内部 return 或 throw，这里只是让编译器满意
        return 0;
    }

    /** 睡一会儿，被打断就恢复中断标记并继续（不吞 InterruptedException）。 */
    private void sleepQuietly(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * 订单取消 / 退款时回滚库存。
     *
     * <p><b>为什么回滚要容忍失败</b>：这段代码在「取消订单」的链路里跑，
     * 而取消订单是顾客的权利，不能因为库存回滚失败就让顾客取消不了——
     * 那会把一个内部一致性问题变成用户投诉。
     * 所以单条回滚失败只记 warn 日志（{@code decreaseSold} 返回 0 表示已售不够减，
     * 通常意味着重复回滚），继续处理其余明细。
     *
     * <p>不抛异常另一个理由：{@code @Transactional} 里抛出会让整个取消动作回滚，
     * 订单又变回「未取消」，顾客点两次取消都不成功，实际库存却没变——更糟。
     *
     * <p>已沽清的菜不回滚标记：沽清是商家的经营决定，退款不会让它重新开卖。
     */
    @Transactional(rollbackFor = Exception.class)
    public void restoreForOrder(List<StockItem> items) {
        restoreForOrder(items, LocalDate.now());
    }

    /** 取消 / 退款回滚库存（可指定日期，补单与测试场景用）。 */
    @Transactional(rollbackFor = Exception.class)
    public void restoreForOrder(List<StockItem> items, LocalDate date) {
        List<StockItem> merged = normalize(items);
        if (merged.isEmpty()) {
            return;
        }
        LocalDate day = date == null ? LocalDate.now() : date;

        for (StockItem item : merged) {
            int affected = dishStockMapper.decreaseSold(item.getDishId(), day, item.getQty());
            if (affected != 1) {
                // 不抛错：见方法注释。日志留痕，运维可以按 dishId + date 核对
                log.warn("库存回滚未生效（已售不足或记录缺失） dishId={} qty={} date={}",
                        item.getDishId(), item.getQty(), day);
                continue;
            }
            log.info("取消回滚库存 dishId={} qty={} date={}", item.getDishId(), item.getQty(), day);
        }
    }

    // ==================================================================
    // 归档（给 StockScheduler 用）
    // ==================================================================

    /**
     * 归档 {@code keepDays} 天前的库存与沽清记录，分批删。
     *
     * <p><b>为什么归档而不是一直留着</b>：{@code dish_stock} 一天一道菜一行，
     * 100 道菜一年就是 3.6 万行，三年十万行。列表查询只查当天（有索引），
     * 但备份体积、迁移时间、误操作影响面都随行数线性增长。
     * 30 天足够覆盖「上周那天下雨」这类回溯，更早的数据属于报表范畴，
     * 该进统计表而不是留在业务表里。
     *
     * <p><b>为什么分批</b>：一次 DELETE 十万行会长时间持有行锁与间隙锁，
     * 期间商家的库存操作全部排队等锁。每批 {@code batchSize} 行，
     * 锁的持有时间以毫秒计，商家的操作最多多等一次短锁。
     *
     * @return 实际删除的库存行数（沽清记录条数另计，见日志）
     */
    @Transactional(rollbackFor = Exception.class)
    public int archiveOlderThan(LocalDate before, int batchSize) {
        if (before == null) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "请指定归档截止日期");
        }
        int safeBatch = batchSize <= 0 ? 500 : batchSize;
        // 先删记录再删库存：反过来的话中途失败会留下「记录指向已删除的库存行」，
        // 虽然两张表没有外键，但排障时对着孤儿记录会多花时间
        int records = 0;
        int soldoutDeleted;
        do {
            soldoutDeleted = dishStockMapper.deleteSoldoutRecordsBefore(before, safeBatch);
            records += soldoutDeleted;
        } while (soldoutDeleted >= safeBatch);

        int stocks = 0;
        int stockDeleted;
        do {
            stockDeleted = dishStockMapper.deleteBefore(before, safeBatch);
            stocks += stockDeleted;
        } while (stockDeleted >= safeBatch);

        log.info("库存归档完成 截止日期={} 删除库存 {} 行 / 沽清记录 {} 条",
                before, stocks, records);
        return stocks;
    }

    // ==================================================================
    // 内部工具
    // ==================================================================

    /** 把明细合并成「菜品 → 总份数」，并校验每一项合法。 */
    private List<StockItem> normalize(List<StockItem> items) {
        if (items == null || items.isEmpty()) {
            return Collections.emptyList();
        }
        Map<Long, Integer> merged = new LinkedHashMap<>();
        for (StockItem item : items) {
            if (item == null || item.getDishId() == null) {
                // 套餐明细没有 dishId，调用方应过滤；走到这里说明调用方漏了，直接跳过而不是报错
                continue;
            }
            if (item.getQty() <= 0) {
                throw new BusinessException(ErrorCode.PARAM_ERROR,
                        "菜品份数必须大于 0，请检查购物车");
            }
            Integer old = merged.get(item.getDishId());
            merged.put(item.getDishId(), old == null ? item.getQty() : old + item.getQty());
        }
        List<StockItem> result = new ArrayList<>(merged.size());
        for (Map.Entry<Long, Integer> entry : merged.entrySet()) {
            result.add(new StockItem(entry.getKey(), entry.getValue()));
        }
        // 按菜品 id 升序排列再返回 —— 这是防死锁的关键一步。
        //
        // 原因：一笔订单要扣多道菜时，会依次给这些 dish_stock 行加行锁。
        // 若两笔订单的菜品顺序相反（A 单：宫保鸡丁→米饭，B 单：米饭→宫保鸡丁），
        // A 锁住鸡丁等米饭、B 锁住米饭等鸡丁，MySQL 检测到环路就杀一个。
        // 统一按 id 升序，所有事务的加锁顺序一致，环路不可能形成。
        //
        // 这个 bug 在 W14 把库存接进下单后暴露：320 并发下单出现 8 次死锁。
        // 光加重试能掩盖，但排序才是从根上减少它 —— 两者都做。
        result.sort(Comparator.comparing(StockItem::getDishId));
        return result;
    }

    /**
     * 扣减失败后补查一次，生成能看懂的异常。
     *
     * <p>只在失败路径调用：正常下单不会多一次查询。
     */
    private BusinessException inventoryShortage(StockItem item, LocalDate day) {
        DishStock stock = dishStockMapper.selectOneByDishAndDate(item.getDishId(), day);
        String name = dishName(item.getDishId());
        if (stock == null) {
            // 刚补建过还查不到：并发下被别的请求删了或事务隔离级别异常
            return new BusinessException(ErrorCode.BUSINESS_ERROR,
                    name + " 库存状态异常，请刷新菜单后重试");
        }
        if (isManualSoldout(stock)) {
            return new BusinessException(ErrorCode.BUSINESS_ERROR,
                    name + " 今日已沽清，换一道菜吧");
        }
        int remain = remainOf(stock);
        if (remain <= 0) {
            return new BusinessException(ErrorCode.BUSINESS_ERROR,
                    name + " 今日已售完，明天再来吧");
        }
        return new BusinessException(ErrorCode.BUSINESS_ERROR,
                name + " 今日仅剩 " + remain + " 份，请减少数量");
    }

    /** 拼「XX 今日仅剩」用的菜名；菜品不存在时给一个不会误导的兜底。 */
    private String dishName(Long dishId) {
        Dish dish = dishMapper.selectById(dishId);
        if (dish == null || dish.getName() == null || dish.getName().trim().isEmpty()) {
            return "菜品 " + dishId;
        }
        return dish.getName();
    }

    private void requireDish(Long dishId) {
        if (dishId == null) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "请选择菜品");
        }
        if (dishMapper.selectById(dishId) == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "菜品不存在或已删除，请刷新菜单");
        }
    }

    private boolean isUnlimited(DishStock stock) {
        Integer total = stock.getTotalStock();
        return total == null || total == UNLIMITED;
    }

    private boolean isManualSoldout(DishStock stock) {
        return stock.getSoldout() != null && stock.getSoldout() == 1;
    }

    /** 剩余份数；不限量返回 0（调用方应先判 {@link #isUnlimited}）。 */
    private int remainOf(DishStock stock) {
        int total = stock.getTotalStock() == null ? UNLIMITED : stock.getTotalStock();
        int sold = stock.getSoldCount() == null ? 0 : stock.getSoldCount();
        return total - sold;
    }

    /**
     * 平铺行 → 展示 VO。所有「剩余 / 百分比 / 能不能卖」的派生逻辑集中在这里，
     * 列表、预警、详情、批量四处的口径才不会各写一遍而慢慢分叉。
     */
    private DishStockVO toVO(DishStockRow row, LocalDate day) {
        DishStockVO vo = new DishStockVO();
        vo.setDishId(row.getDishId());
        vo.setDishName(row.getDishName());
        vo.setDishStatus(row.getDishStatus());
        vo.setPrice(row.getPrice());
        vo.setStockDate(day);

        int total = row.getTotalStock() == null ? UNLIMITED : row.getTotalStock();
        int sold = row.getSoldCount() == null ? 0 : row.getSoldCount();
        boolean manualSoldout = row.getSoldout() != null && row.getSoldout() == 1;
        boolean unlimited = total == UNLIMITED;

        vo.setTotalStock(total);
        vo.setSoldCount(sold);
        vo.setUnlimited(unlimited);
        vo.setRemainCount(unlimited ? null : Math.max(total - sold, 0));
        vo.setSoldoutPercent(unlimited ? null : percent(sold, total));

        boolean soldOutByCount = !unlimited && sold >= total;
        boolean cannotSell = manualSoldout || soldOutByCount;
        vo.setSoldout(cannotSell);
        if (manualSoldout) {
            // 手工沽清优先于「已售完」：商家主动关的时候，他要知道的就是「我关了」
            vo.setSoldoutReason("已沽清");
        } else if (soldOutByCount) {
            vo.setSoldoutReason("已售完");
        } else {
            vo.setSoldoutReason(null);
        }
        return vo;
    }

    /** 当天没有库存行时的视图：按不限量处理（顾客能点、商家看到「未设置」）。 */
    private DishStockVO emptyVO(Dish dish, LocalDate day) {
        DishStockRow row = new DishStockRow();
        row.setDishId(dish.getId());
        row.setDishName(dish.getName());
        row.setDishStatus(dish.getStatus());
        row.setPrice(dish.getPrice());
        row.setTotalStock(UNLIMITED);
        row.setSoldCount(0);
        row.setSoldout(0);
        return toVO(row, day);
    }

    /** 售出百分比：0-100 整数。总量为 0（理论上不该走到这里）时返回 0 而不是除零。 */
    private Integer percent(int sold, int total) {
        if (total <= 0) {
            return 0;
        }
        int value = Math.round(sold * 100.0f / total);
        return Math.max(0, Math.min(value, 100));
    }

    private String actionText(Integer action) {
        if (action == null) {
            return "";
        }
        if (action == StockSoldoutRecord.ACTION_SOLDOUT) {
            return "沽清";
        }
        if (action == StockSoldoutRecord.ACTION_RESTORE) {
            return "恢复售卖";
        }
        return "";
    }

    /** 空串转 null：唯一索引列与可空文本列都遵守这一条，避免空串参与比较。 */
    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
