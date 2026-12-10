package com.yunshan.finance.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.yunshan.finance.entity.RefundRecord;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDate;
import java.util.Map;

/**
 * 退款流水取数。
 *
 * <p><b>写入为什么不写在这里</b>：退款是「插流水 + CAS 改订单状态」两步，
 * 规则与事务边界都在 {@code RefundService#apply}，Mapper 只负责落库与取数。
 * 把规则拆到 Mapper 里（例如 IFNULL 兜底、状态过滤）会让同一个判断散落两处。
 *
 * <p><b>时间口径</b>：所有按日期范围的统计都用
 * {@code create_time >= from AND create_time < to + 1 天}，
 * <b>不用 {@code DATE(create_time) = ?}</b> —— 后者对列做函数运算，用不上
 * {@code idx_refund_time} 索引，表一大就全表扫。
 */
@Mapper
public interface RefundRecordMapper extends BaseMapper<RefundRecord> {

    /**
     * 日期区间内的退款汇总：退款总额 + 退款单数。
     *
     * <p>返回的是原始聚合值，<b>平均退款额由 Service 用 BigDecimal 算</b>，
     * 不在 SQL 里除 —— 金额的除法口径（几位小数、怎么舍入）只允许有一个实现，
     * 否则报表和流水页会给出两个略有差异的「平均」。
     *
     * @param from 起始日（含）
     * @param to   结束日（含）
     */
    @Select("SELECT COUNT(*) AS refundCount, IFNULL(SUM(amount), 0) AS totalAmount "
            + "FROM refund_record "
            + "WHERE create_time >= #{from} AND create_time < DATE_ADD(#{to}, INTERVAL 1 DAY)")
    Map<String, Object> sumByRange(@Param("from") LocalDate from, @Param("to") LocalDate to);
}
