package com.yunshan.marketing.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.yunshan.marketing.entity.CouponUseRecord;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * 核销流水读写。
 *
 * <p>这里刻意<b>不提供 delete</b>：流水是审计证据。
 * 「这张券到底用没用过」这类客诉，只有流水能回答。
 */
@Mapper
public interface CouponUseRecordMapper extends BaseMapper<CouponUseRecord> {

    /** 按订单取回退目标：一张订单最多一张券，用 List 是为了不因脏数据抛异常。 */
    @Select("SELECT * FROM coupon_use_record WHERE order_id = #{orderId} AND reverted = 0 LIMIT 1")
    CouponUseRecord selectActiveByOrderId(@Param("orderId") Long orderId);

    /** 抵扣总额：只算未回退的，退款那部分不该计入「券让了多少钱」。 */
    @Select("SELECT IFNULL(SUM(discount_amount), 0) FROM coupon_use_record WHERE reverted = 0")
    BigDecimal sumDiscount();

    /** 指定用户最近 N 条核销流水，供后台核销明细查看。 */
    @Select("SELECT * FROM coupon_use_record ORDER BY id DESC LIMIT #{limit}")
    List<CouponUseRecord> selectRecent(@Param("limit") int limit);

    /** 按模板看核销情况：领了多少、用了多少、抵了多少。 */
    @Select("SELECT t.id AS templateId, t.name AS name, t.issued_count AS issuedCount, "
            + "IFNULL(SUM(CASE WHEN r.reverted = 0 THEN 1 ELSE 0 END), 0) AS usedCount, "
            + "IFNULL(SUM(CASE WHEN r.reverted = 0 THEN r.discount_amount ELSE 0 END), 0) AS discountAmount "
            + "FROM coupon_template t "
            + "LEFT JOIN coupon c ON c.template_id = t.id "
            + "LEFT JOIN coupon_use_record r ON r.coupon_id = c.id "
            + "WHERE t.deleted = 0 "
            + "GROUP BY t.id, t.name, t.issued_count ORDER BY t.id DESC")
    List<Map<String, Object>> statsByTemplate();
}
