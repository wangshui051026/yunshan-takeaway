package com.yunshan.finance.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * 财务报表的全部取数 SQL（纯注解，不建 XML）。
 *
 * <p><b>一个文件装完所有报表查询，为什么不做成三四个 Mapper</b>：这些查询共享同一套口径
 * （哪些状态算成交、时间按哪一列归天、金额怎么聚合）。口径散在几个文件里，改一处忘一处，
 * 报表之间就会互相打架。放在一起，改口径时一眼能看到全部受影响的地方。
 *
 * <h3>三条全模块统一的口径（改之前先读这段，改完要同步 service 注释和测试）</h3>
 *
 * <ol>
 *   <li><b>「成交」= 状态 2/3/4/5</b>。待付款（1）还没给钱、已取消（6）从来没给钱、
 *       已退款（7）的钱已经退回去了。这和商家端 {@code ShopStatsMapper} 是同一套口径——
 *       两端口径不一致，商家和后台对同一段时间会报出两个营业额。</li>
 *   <li><b>钱按「动账时间」归天，不按「下单时间」归天</b>：
 *       收款看 {@code payment_record.pay_time}，退款看 {@code refund_record.create_time}。
 *       这样「这一天的净收入」= 这一天账上真实净流入，能和银行/支付流水逐笔对得上。
 *       代价是跨天退款的单子会把两天的报表都影响一点——这是财务上正确的做法，
 *       按原下单日冲回反而要去改历史已封账的对账表，那才是不可接受的。</li>
 *   <li><b>时间区间一律写成半开区间</b> {@code col >= from AND col < to + 1 天}，
 *       <b>禁止 {@code DATE(col) = ?} 或 {@code BETWEEN}</b>：
 *       <ul>
 *         <li>对列套函数会让 {@code idx_orders_user(status, order_time)} /
 *             {@code idx_refund_time} 这些索引直接失效，表一大就全表扫；</li>
 *         <li>{@code BETWEEN '2026-01-01' AND '2026-01-02'} 只覆盖到 01-02 的 00:00:00，
 *             当天的数据会被静默漏掉。半开区间没有这个歧义。</li>
 *       </ul>
 *   </li>
 * </ol>
 *
 * <h3>SQL 安全</h3>
 * <p>本文件<b>全部参数都是 {@code #{...}} 占位</b>，没有一处 {@code ${}}。
 * 日期、条数上限、分页量都走预编译参数——{@code LIMIT #{limit}} 在 MySQL 的
 * 预编译语句里是合法的，不需要为了「LIMIT 不能占位」去拼字符串。
 * 这是项目红线：一旦开了拼接的口子，下一个改这个文件的人会跟着拼。
 *
 * <h3>为什么返回 {@code Map} 而不是实体</h3>
 * <p>这些是多表聚合结果，没有对应的表，硬造一个实体只会让「这个字段到底落哪个表」变模糊。
 * 每个别名都是显式 camelCase（MyBatis 的 map-underscore-to-camel-case 对 Map 结果
 * <b>不生效</b>，别名必须自己写对），由 Service 转成 VO 并做空值兜底。
 */
@Mapper
public interface FinanceStatsMapper {

    /**
     * 区间汇总的公共 SQL：六个标量子查询拼成一行。
     *
     * <p><b>为什么用标量子查询而不是 JOIN 几张表再 GROUP BY</b>：
     * 收款（payment_record）、退款（refund_record）、订单（orders）是三张表的
     * <b>一对多 / 一对一混合</b>关系。JOIN 到一起再 SUM 会互相放大——一单对应一条支付、
     * 但可能对应多条明细，聚合后金额翻倍，而且这种错很难在报表上看出来（数字只是"大了点"）。
     * 标量子查询各自独立聚合，行数永远是 1，不存在放大。
     *
     * <p>六个数各自独立，也意味着某个表当天没数据时该列是 NULL —— 全部套 {@code IFNULL}，
     * 让「没有数据」和「0 元」在 VO 上看起来一致（前端画图不会因为 null 断线）。
     */
    String RANGE_SUMMARY_COLUMNS =
            "SELECT "
                    // 单量：全部状态。它衡量"这天有多少人下单"，跟钱无关，所以不筛状态。
                    + "(SELECT COUNT(*) FROM orders o WHERE o.order_time >= #{from} "
                    + "AND o.order_time < DATE_ADD(#{to}, INTERVAL 1 DAY)) AS orderCount, "
                    // 支付笔数：客单价的分母。
                    + "(SELECT COUNT(*) FROM payment_record p WHERE p.status = 1 "
                    + "AND p.pay_time >= #{from} AND p.pay_time < DATE_ADD(#{to}, INTERVAL 1 DAY)) AS paidCount, "
                    // 退款笔数。
                    + "(SELECT COUNT(*) FROM refund_record r WHERE r.create_time >= #{from} "
                    + "AND r.create_time < DATE_ADD(#{to}, INTERVAL 1 DAY)) AS refundCount, "
                    // 收款总额：只算支付成功的流水（status=1）。
                    + "(SELECT IFNULL(SUM(p.amount), 0) FROM payment_record p WHERE p.status = 1 "
                    + "AND p.pay_time >= #{from} AND p.pay_time < DATE_ADD(#{to}, INTERVAL 1 DAY)) AS grossAmount, "
                    // 退款总额。
                    + "(SELECT IFNULL(SUM(r.amount), 0) FROM refund_record r WHERE r.create_time >= #{from} "
                    + "AND r.create_time < DATE_ADD(#{to}, INTERVAL 1 DAY)) AS refundAmount, "
                    // 券抵扣总额：只算成交单。没成交的单券会退回，算进来会让"让利"虚高。
                    + "(SELECT IFNULL(SUM(o.coupon_amount), 0) FROM orders o "
                    + "WHERE o.status IN (2, 3, 4, 5) AND o.order_time >= #{from} "
                    + "AND o.order_time < DATE_ADD(#{to}, INTERVAL 1 DAY)) AS couponAmount, "
                    // 客单价 = 收款 / 支付笔数。**除法只在这里实现一次**，
                    // Service 直接用这个值，不再自己算 —— 两处各算一次，
                    // 报表页和 CSV 迟早会给出两个不一样的"平均"。
                    // 分母为 0 时 SUM/COUNT 得到 NULL，IFNULL 兜成 0.00。
                    // MySQL 对 DECIMAL 的 ROUND 是四舍五入（金额非负，等价于 HALF_UP）。
                    + "(SELECT IFNULL(ROUND(SUM(p.amount) / NULLIF(COUNT(*), 0), 2), 0) "
                    + "FROM payment_record p WHERE p.status = 1 "
                    + "AND p.pay_time >= #{from} AND p.pay_time < DATE_ADD(#{to}, INTERVAL 1 DAY)) AS avgTicket";

    /**
     * 某一天的汇总：订单总数、已支付单数、退款单数、收款总额、退款总额、券抵扣总额、客单价。
     *
     * <p>单独一条 @Select 而不是复用 {@link #rangeSummary}：单日是最热的调用路径
     * （看板、日对账、CSV 都走它），SQL 里少一层参数运算；两者口径由测试锁死一致。
     */
    @Select("SELECT "
            + "(SELECT COUNT(*) FROM orders o WHERE o.order_time >= #{date} "
            + "AND o.order_time < DATE_ADD(#{date}, INTERVAL 1 DAY)) AS orderCount, "
            + "(SELECT COUNT(*) FROM payment_record p WHERE p.status = 1 "
            + "AND p.pay_time >= #{date} AND p.pay_time < DATE_ADD(#{date}, INTERVAL 1 DAY)) AS paidCount, "
            + "(SELECT COUNT(*) FROM refund_record r WHERE r.create_time >= #{date} "
            + "AND r.create_time < DATE_ADD(#{date}, INTERVAL 1 DAY)) AS refundCount, "
            + "(SELECT IFNULL(SUM(p.amount), 0) FROM payment_record p WHERE p.status = 1 "
            + "AND p.pay_time >= #{date} AND p.pay_time < DATE_ADD(#{date}, INTERVAL 1 DAY)) AS grossAmount, "
            + "(SELECT IFNULL(SUM(r.amount), 0) FROM refund_record r WHERE r.create_time >= #{date} "
            + "AND r.create_time < DATE_ADD(#{date}, INTERVAL 1 DAY)) AS refundAmount, "
            + "(SELECT IFNULL(SUM(o.coupon_amount), 0) FROM orders o "
            + "WHERE o.status IN (2, 3, 4, 5) AND o.order_time >= #{date} "
            + "AND o.order_time < DATE_ADD(#{date}, INTERVAL 1 DAY)) AS couponAmount, "
            + "(SELECT IFNULL(ROUND(SUM(p.amount) / NULLIF(COUNT(*), 0), 2), 0) "
            + "FROM payment_record p WHERE p.status = 1 "
            + "AND p.pay_time >= #{date} AND p.pay_time < DATE_ADD(#{date}, INTERVAL 1 DAY)) AS avgTicket")
    Map<String, Object> dailySummary(@Param("date") LocalDate date);

    /**
     * 区间汇总，字段与 {@link #dailySummary} 完全一致。
     *
     * <p>周报 / 月报 / 自定义区间的营收报表走这一条。
     */
    @Select(RANGE_SUMMARY_COLUMNS)
    Map<String, Object> rangeSummary(@Param("from") LocalDate from, @Param("to") LocalDate to);

    /**
     * 24 小时下单分布（只返回<b>有单的小时</b>，缺的小时由 Service 补 0）。
     *
     * <p>为什么不在 SQL 里硬凑出 24 行：那需要一张数字辅助表或者 UNION 24 次，
     * 为一个纯展示的补零做这么重的 SQL 不值得。Service 拿 {@code int[24]} 索引回填，
     * 逻辑一眼能看懂，也不受 SQL 方言影响。
     *
     * <p>口径是<b>成交单</b>（2/3/4/5）：待付款最终多半超时取消，算进来会把"人气"虚高，
     * 商家照着加人手反而亏。已退款单同样排除，它不产生营收。
     */
    @Select("SELECT HOUR(o.order_time) AS hour, COUNT(*) AS orderCount, "
            + "IFNULL(SUM(o.amount), 0) AS amount "
            + "FROM orders o WHERE o.status IN (2, 3, 4, 5) "
            + "AND o.order_time >= #{date} AND o.order_time < DATE_ADD(#{date}, INTERVAL 1 DAY) "
            + "GROUP BY HOUR(o.order_time) ORDER BY hour")
    List<Map<String, Object>> hourlyDistribution(@Param("date") LocalDate date);

    /**
     * 分类销售（分类名 / 份数 / 金额）。
     *
     * <p><b>只统计单品，不含套餐</b>：套餐在 {@code order_detail} 里 {@code dish_id} 为空，
     * 没有分类归属（套餐有自己的 category，但那是 type=2 的另一套分类）。
     * 硬把两套分类塞进一张表会让「川菜卖了多少」这个问题的分子分母都不对。
     * 套餐单独有销售排行，占比不参与——这个取舍和商家端 {@code ShopStatsMapper#categoryShare}
     * 保持一致，不然两端看到的分类占比不一样。
     *
     * <p><b>不附加 {@code dish.deleted = 0}</b>：菜品下架/删除之后，它历史卖出去的份数
     * 依然属于它当时的分类。这里是"复盘历史"，不是"当前菜单"，加删除过滤会让历史总额
     * 随菜单维护而缩水。
     */
    @Select("SELECT c.name AS categoryName, IFNULL(SUM(d.number), 0) AS quantity, "
            + "IFNULL(SUM(d.amount), 0) AS amount "
            + "FROM order_detail d "
            + "JOIN orders o ON o.id = d.order_id "
            + "JOIN dish dd ON dd.id = d.dish_id "
            + "JOIN category c ON c.id = dd.category_id "
            + "WHERE o.status IN (2, 3, 4, 5) AND d.dish_id IS NOT NULL "
            + "AND o.order_time >= #{from} AND o.order_time < DATE_ADD(#{to}, INTERVAL 1 DAY) "
            + "GROUP BY c.id, c.name ORDER BY amount DESC, quantity DESC")
    List<Map<String, Object>> categorySales(@Param("from") LocalDate from, @Param("to") LocalDate to);

    /**
     * 菜品销售排行（Top N）。
     *
     * <p>沿用商家端已经踩出来的三条经验，别再重新踩一遍：
     * <ol>
     *   <li><b>只排单品</b>（{@code dish_id IS NOT NULL}），套餐不混进来——
     *       两种颗粒度混排后「米饭 3 份」和「双人套餐 2 份」会挨在一起，读榜的人算不出客单；</li>
     *   <li><b>只按 dish_id 分组</b>，不按名字。菜品改名后历史订单留着旧名快照，
     *       按名字分组会把同一道菜拆成两行，而且谁都不够冲第一；</li>
     *   <li><b>名字取当前菜品名</b>（LEFT JOIN dish 且 {@code deleted = 0}），
     *       改过名的菜在榜上只有一个正确名字；菜被逻辑删除时回落成订单里的历史快照名。</li>
     * </ol>
     *
     * <p>{@code ORDER BY} 带第二排序键 {@code dishId}：销量并列时按 id 排，
     * 保证同一份数据每次请求的榜单顺序完全一致（否则前端会看到两次刷新名次互换）。
     */
    @Select("SELECT d.dish_id AS dishId, IFNULL(MAX(dd.name), MAX(d.name)) AS name, "
            + "IFNULL(SUM(d.number), 0) AS quantity, IFNULL(SUM(d.amount), 0) AS amount "
            + "FROM order_detail d "
            + "JOIN orders o ON o.id = d.order_id "
            + "LEFT JOIN dish dd ON dd.id = d.dish_id AND dd.deleted = 0 "
            + "WHERE o.status IN (2, 3, 4, 5) AND d.dish_id IS NOT NULL "
            + "AND o.order_time >= #{from} AND o.order_time < DATE_ADD(#{to}, INTERVAL 1 DAY) "
            + "GROUP BY d.dish_id ORDER BY quantity DESC, dishId ASC LIMIT #{limit}")
    List<Map<String, Object>> dishSales(@Param("from") LocalDate from, @Param("to") LocalDate to,
                                        @Param("limit") int limit);

    /**
     * 支付方式分布（笔数 / 金额）。
     *
     * <p>数据源是 {@code payment_record} 而不是 {@code orders.pay_method}：
     * 订单上的 pay_method 是"选的哪种"，支付流水上的才是"真的走通了哪种"，
     * 而失败的支付不该进分布。{@code status = 1} 就是这一层过滤。
     */
    @Select("SELECT p.pay_method AS payMethod, COUNT(*) AS orderCount, "
            + "IFNULL(SUM(p.amount), 0) AS amount "
            + "FROM payment_record p WHERE p.status = 1 "
            + "AND p.pay_time >= #{from} AND p.pay_time < DATE_ADD(#{to}, INTERVAL 1 DAY) "
            + "GROUP BY p.pay_method ORDER BY orderCount DESC")
    List<Map<String, Object>> paymentMethodStats(@Param("from") LocalDate from, @Param("to") LocalDate to);

    /**
     * 退款原因 TOP（按 reason 原话分组计数）。
     *
     * <p><b>不做关键词归类</b>（比如把"菜凉了""送太慢"合成"服务问题"）：
     * 归类规则一旦写死在 SQL 里，就等于把"业务判断"下沉进了 Mapper，
     * 而运营想换一套归类方式时得改代码发版。这里只按原话如实计数，归类交给前端或运营。
     *
     * <p>空原因归成「未填写」而不是丢掉：{@code reason} 允许为空，
     * 丢掉会让 TOP 合计小于退款总数，对不上账。用 {@code NULLIF(TRIM(reason), '')}
     * 把空串也归进同一桶（空串和 NULL 在统计上是一回事）。
     * <b>GROUP BY 里重复写整个表达式</b>而不是用别名，是为了在开启
     * {@code ONLY_FULL_GROUP_BY} 的 MySQL 8 上也不会报错。
     */
    @Select("SELECT IFNULL(NULLIF(TRIM(r.reason), ''), '未填写') AS reason, "
            + "COUNT(*) AS refundCount, IFNULL(SUM(r.amount), 0) AS amount "
            + "FROM refund_record r WHERE r.create_time >= #{from} "
            + "AND r.create_time < DATE_ADD(#{to}, INTERVAL 1 DAY) "
            + "GROUP BY IFNULL(NULLIF(TRIM(r.reason), ''), '未填写') "
            + "ORDER BY refundCount DESC, amount DESC")
    List<Map<String, Object>> refundReasons(@Param("from") LocalDate from, @Param("to") LocalDate to);

    /**
     * 星期几的下单规律（1 = 周一 … 7 = 周日），<b>含日均单量与日均金额</b>。
     *
     * <p>{@code WEEKDAY()} 是 0=周一…6=周日，{@code DAYOFWEEK()} 是 1=周日…7=周六；
     * 选 WEEKDAY()+1 是因为它和「1 周一」的直觉一致，也和 {@code java.time.DayOfWeek}
     * 的 {@code getValue()} 完全对齐，Service 侧不需要再做一次映射翻译。
     *
     * <p>{@code dayCount} 是「该星期几在区间内出现了几天」，也就是日均的分母。
     *
     * <p><b>日均 = 总量 / 天数，不是 AVG(每单金额)</b>：前者回答"周一该备多少菜"，
     * 后者回答"平均一单多少钱"——两个完全不同的问题。
     * 除法在 SQL 里做一次（{@code NULLIF} 防除零），Service 直接读结果，
     * 不再自己除一遍：同日均值的两处实现迟早会出现 0.01 的差异。
     * 分母是聚合值，不能复用同层别名，所以把 {@code COUNT(DISTINCT DATE(...))} 再写一遍。
     */
    @Select("SELECT WEEKDAY(o.order_time) + 1 AS weekday, COUNT(*) AS orderCount, "
            + "COUNT(DISTINCT DATE(o.order_time)) AS dayCount, IFNULL(SUM(o.amount), 0) AS amount, "
            + "IFNULL(ROUND(COUNT(*) / NULLIF(COUNT(DISTINCT DATE(o.order_time)), 0), 2), 0) AS avgOrderCount, "
            + "IFNULL(ROUND(SUM(o.amount) / NULLIF(COUNT(DISTINCT DATE(o.order_time)), 0), 2), 0) AS avgAmount "
            + "FROM orders o WHERE o.status IN (2, 3, 4, 5) "
            + "AND o.order_time >= #{from} AND o.order_time < DATE_ADD(#{to}, INTERVAL 1 DAY) "
            + "GROUP BY WEEKDAY(o.order_time) + 1 ORDER BY weekday")
    List<Map<String, Object>> weekdayPattern(@Param("from") LocalDate from, @Param("to") LocalDate to);

    /**
     * 复购分析：区间内下过单的客户里，几单以上算老客、其中多少人是新客。
     *
     * <p>三个数一次算出来，因为分母必须完全一致：<b>分三次查，中间有人下单就会对不上</b>
     * （总人数 10，复购 4，新客 7，加起来不等于 10，报表就自相矛盾了）。
     *
     * <p>口径：
     * <ul>
     *   <li>{@code totalCustomers}：区间内成交单（2/3/4/5）去重后的人数；</li>
     *   <li>{@code repeatCustomers}：其中区间内下了 2 单及以上的人数——这就是「复购」；</li>
     *   <li>{@code newCustomers}：其中在区间开始<b>之前一单都没有</b>的人数（真·新客）。</li>
     * </ul>
     * 新客判定必须查「区间之前有没有单」，不能在区间内取 MIN(order_time)——
     * 老客户在区间内的第一单也晚于区间起点，那样所有人都会被算成新客。
     *
     * <p>{@code SUM(CASE ...)} 外面套 {@code IFNULL}：区间内一单都没有时
     * 子查询返回空集，SUM 是 NULL 而不是 0。前端拿到 null 会画出「NaN%」。
     * 这里的 CASE 是分桶计数，不是业务规则判断——"什么算成交"已经写在 WHERE 里了。
     */
    @Select("SELECT COUNT(*) AS totalCustomers, "
            + "IFNULL(SUM(CASE WHEN t.orderCount >= 2 THEN 1 ELSE 0 END), 0) AS repeatCustomers, "
            + "IFNULL(SUM(CASE WHEN t.priorCount = 0 THEN 1 ELSE 0 END), 0) AS newCustomers "
            + "FROM (SELECT o.user_id AS userId, COUNT(*) AS orderCount, "
            + "(SELECT COUNT(*) FROM orders p WHERE p.user_id = o.user_id "
            + "AND p.status IN (2, 3, 4, 5) AND p.order_time < #{from}) AS priorCount "
            + "FROM orders o WHERE o.status IN (2, 3, 4, 5) "
            + "AND o.order_time >= #{from} AND o.order_time < DATE_ADD(#{to}, INTERVAL 1 DAY) "
            + "GROUP BY o.user_id) t")
    Map<String, Object> customerRetention(@Param("from") LocalDate from, @Param("to") LocalDate to);

    /**
     * 趋势图用的按天流水（day / orderCount / amount），退款另列一列。
     *
     * <p>趋势要按天、按周、按月三种粒度出图。做法是<b>只查最细的"天"</b>，
     * 周/月在 Service 里把天累加——而不是写三条不同粒度的 SQL。
     * 三条 SQL 意味着三种口径，迟早有一天它们会不一致；一条天粒度 SQL 累加上去，
     * 周合计天然等于那 7 天的日合计之和，报表自己就能对上。
     *
     * <p>返回的是<b>有数据的日期</b>，缺的日期由 Service 补 0——同样是为了画图不断线。
     */
    @Select("SELECT DATE(o.order_time) AS day, COUNT(*) AS orderCount, "
            + "IFNULL(SUM(o.amount), 0) AS amount "
            + "FROM orders o WHERE o.status IN (2, 3, 4, 5) "
            + "AND o.order_time >= #{from} AND o.order_time < DATE_ADD(#{to}, INTERVAL 1 DAY) "
            + "GROUP BY DATE(o.order_time) ORDER BY day")
    List<Map<String, Object>> dailyTrend(@Param("from") LocalDate from, @Param("to") LocalDate to);

    /**
     * 按天的收款 / 退款 / 收款笔数（钱的口径，用于导出与对账比对）。
     *
     * <p>刻意与 {@link #dailyTrend} 分开：{@code dailyTrend} 是"业务量"（订单金额），
     * 这个是"资金流"（实际收到的钱）。两者在跨天退款、券抵扣的场景下<b>本来就不相等</b>，
     * 合成一条 SQL 再用 CASE WHEN 分别算，只会让人以为它们应该相等。
     *
     * <p>带 {@code paidCount} 是为了让导出 CSV 能逐日算客单价。客单价的分母必须是
     * 「当天支付笔数」而不是「当天下单数」——退款单和待付款单都不进分母。
     */
    @Select("SELECT d.day AS day, IFNULL(SUM(d.paidCount), 0) AS paidCount, "
            + "IFNULL(SUM(d.gross), 0) AS grossAmount, IFNULL(SUM(d.refund), 0) AS refundAmount "
            + "FROM ("
            + "SELECT DATE(p.pay_time) AS day, COUNT(*) AS paidCount, SUM(p.amount) AS gross, 0 AS refund "
            + "FROM payment_record p WHERE p.status = 1 "
            + "AND p.pay_time >= #{from} AND p.pay_time < DATE_ADD(#{to}, INTERVAL 1 DAY) "
            + "GROUP BY DATE(p.pay_time) "
            + "UNION ALL "
            + "SELECT DATE(r.create_time) AS day, 0 AS paidCount, 0 AS gross, SUM(r.amount) AS refund "
            + "FROM refund_record r WHERE r.create_time >= #{from} "
            + "AND r.create_time < DATE_ADD(#{to}, INTERVAL 1 DAY) "
            + "GROUP BY DATE(r.create_time)"
            + ") d GROUP BY d.day ORDER BY day")
    List<Map<String, Object>> dailyCashFlow(@Param("from") LocalDate from, @Param("to") LocalDate to);
}
