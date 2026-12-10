package com.yunshan.marketing.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.yunshan.marketing.entity.CouponTemplate;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.Map;

/**
 * 券模板读写。除了常规 CRUD，这里只有两类「必须落在 SQL 里」的语句：
 * 发行量的 CAS 扣减，和统计聚合。
 */
@Mapper
public interface CouponTemplateMapper extends BaseMapper<CouponTemplate> {

    /**
     * 领券时扣一次发行量（CAS）。
     *
     * <p><b>为什么必须是这一条 SQL，而不是「先查剩余再改」</b>：
     * 两步写法在并发下会超发——两个线程同时读到 {@code issued=99, total=100}，
     * 都认为「还剩一张」，于是发出 101 张。把判断塞进 WHERE 后，
     * InnoDB 的行锁会把这些 UPDATE 串行化，只有一行的 {@code issued_count} 能被推上去。
     *
     * <p>条件里的 {@code status = 1} 不是冗余：模板可能在顾客点「领取」的瞬间被商家停用，
     * 让「停用不能领」这条规则和扣量在同一条语句里成立，就没有中间态可钻。
     *
     * <p>{@code total_count = 0} 表示不限量，此时只累加不设上限。
     *
     * <p>返回 1 表示抢到了这次额度；返回 0 表示「领完了 / 已停用 / 模板不存在」，
     * 调用方必须按失败处理，并另查一次原因给出可读提示。
     */
    @Update("UPDATE coupon_template SET issued_count = issued_count + 1, update_time = NOW() "
            + "WHERE id = #{id} AND deleted = 0 AND status = 1 "
            + "AND (total_count = 0 OR issued_count < total_count)")
    int casIssue(@Param("id") Long id);

    /**
     * 模板维度的汇总，供券统计使用。
     *
     * <p>{@code unlimitedCount} 单独数出来：不限量模板的 {@code total_count = 0}，
     * 直接累加会把发行量算成 0，让人误以为一张都没发。前端据此显示「共 N 张（另有 M 个不限量券）」。
     */
    @Select("SELECT COUNT(*) AS templateCount, "
            + "IFNULL(SUM(total_count), 0) AS issueCount, "
            + "IFNULL(SUM(CASE WHEN total_count = 0 THEN 1 ELSE 0 END), 0) AS unlimitedCount, "
            + "IFNULL(SUM(issued_count), 0) AS issuedCount "
            + "FROM coupon_template WHERE deleted = 0")
    Map<String, Object> templateAgg();

    /** 某模板下「还没用、也没过期」的券有几张 —— 删模板前的拦截依据。 */
    @Select("SELECT COUNT(*) FROM coupon WHERE template_id = #{templateId} "
            + "AND status = 1 AND expire_time > NOW()")
    int countLiveCoupons(@Param("templateId") Long templateId);
}
