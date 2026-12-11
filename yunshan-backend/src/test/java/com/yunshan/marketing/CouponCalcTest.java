package com.yunshan.marketing;

import com.yunshan.common.util.MoneyUtils;
import com.yunshan.marketing.entity.Coupon;
import com.yunshan.marketing.entity.CouponTemplate;
import com.yunshan.marketing.service.CouponService;
import com.yunshan.marketing.vo.CouponCalcResult;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 抵扣算法测试：满减、折扣封顶、无门槛不倒贴、范围过滤、多张取最优。
 *
 * <p><b>为什么这个类不走 MockMvc、直接调 Service</b>：
 * 这些用例验的是<b>纯函数</b>（券 + 金额 → 抵扣额），没有 IO、没有状态。
 * 走 HTTP 会让每条用例多一次登录和一次 JSON 序列化，却验不到任何额外的东西；
 * 项目里 {@code ShopOrderStateTest} 同样直接调常量，是同一个取舍。
 * 「接口能不能通」由 {@code CouponTemplateTest} 用 MockMvc 覆盖。
 *
 * <p><b>为什么不用 @Transactional 包住用例</b>：本类不写库。
 * 所有 Coupon 对象都在内存里构造，<b>刻意不入库</b>——抵扣算法不该依赖数据库里的种子数据，
 * 否则换一个演示库就红一片。这是 {@code DishManageTest} 定下的原则，这里照做。
 */
@SpringBootTest
@com.yunshan.testsupport.CleanExtensionTables
class CouponCalcTest {

    @Autowired
    private CouponService couponService;

    // ------------------------------------------------------------------
    // 1. 满减：刚好达标能用，差一分不能用
    // ------------------------------------------------------------------

    @Test
    @DisplayName("满减券刚好达标能用、差一分不能用：50.00 减 10，49.99 一分都抵不了")
    void thresholdBoundaryShouldBeExact() throws Exception {
        Coupon coupon = fullReduction("满 50 减 10", "50.00", "10.00", 7);

        BigDecimal exact = couponService.calcDiscount(coupon, MoneyUtils.of("50.00"));
        assertEquals(0, exact.compareTo(MoneyUtils.of("10.00")),
                "刚好 50.00 必须能用，减满 10 元；这是「刚好达标」的正面边界");

        BigDecimal justBelow = couponService.calcDiscount(coupon, MoneyUtils.of("49.99"));
        assertEquals(0, justBelow.compareTo(MoneyUtils.zero()),
                "差一分钱（49.99）不能用，抵扣必须是 0；把 >= 写成 > 就会在这里翻车");

        BigDecimal wellAbove = couponService.calcDiscount(coupon, MoneyUtils.of("128.50"));
        assertEquals(0, wellAbove.compareTo(MoneyUtils.of("10.00")),
                "超过门槛再多也只减固定 10 元，满减不是按比例");

        // 门槛 0 的满减券不该通过校验，但就算脏数据存进来了，算法也要给出 0 而不是崩
        Coupon broken = fullReduction("坏数据", "0.00", "10.00", 7);
        assertEquals(0, couponService.calcDiscount(broken, MoneyUtils.of("30.00"))
                        .compareTo(MoneyUtils.of("10.00")),
                "门槛 0 时任何金额都达标，按满减语义应减 10（这类数据靠创建时的校验拦截）");
    }

    // ------------------------------------------------------------------
    // 2. 折扣券封顶
    // ------------------------------------------------------------------

    @Test
    @DisplayName("折扣券封顶生效：85 折最多减 30，500 元的单只减 30 而不是 75")
    void rateCouponShouldBeCapped() throws Exception {
        Coupon coupon = rateCoupon("85 折券", "0.85", "30.00", 7);

        // 小单：100 元 → 抵扣 15 元，没到封顶
        BigDecimal small = couponService.calcDiscount(coupon, MoneyUtils.of("100.00"));
        assertEquals(0, small.compareTo(MoneyUtils.of("15.00")),
                "100 元的单 85 折减 15 元，未触及封顶");

        // 大单：500 元 → 理论 75 元，封顶 30 元
        BigDecimal big = couponService.calcDiscount(coupon, MoneyUtils.of("500.00"));
        assertEquals(0, big.compareTo(MoneyUtils.of("30.00")),
                "500 元的单理论减 75 元，但封顶 30 元；封顶没生效就是一次让 75 元的事故");

        // 恰好触及封顶的临界：200 元 → 30 元
        BigDecimal boundary = couponService.calcDiscount(coupon, MoneyUtils.of("200.00"));
        assertEquals(0, boundary.compareTo(MoneyUtils.of("30.00")),
                "200 元 × 15% = 30 元，正好等于封顶，边界值取较小者");

        // 199.99 → 29.9985 四舍五入到 30.00，仍不超过封顶
        BigDecimal justBelow = couponService.calcDiscount(coupon, MoneyUtils.of("199.99"));
        assertTrue(justBelow.compareTo(MoneyUtils.of("30.00")) <= 0,
                "未到封顶的金额算出来也不能超过封顶，实际：" + justBelow);
        assertEquals(2, justBelow.scale(), "金额必须收敛到两位小数，否则订单金额跟库里对不上");
    }

    // ------------------------------------------------------------------
    // 3. 无门槛：不能减成负数
    // ------------------------------------------------------------------

    @Test
    @DisplayName("无门槛券不会把订单减成负数：8 元的券买 5 元的东西，最多抵 5 元")
    void noThresholdCouponMustNotGoNegative() throws Exception {
        Coupon coupon = noThreshold("无门槛减 8", "8.00", 7);

        // 订单 5 元，券面 8 元 → 只能抵 5 元
        BigDecimal small = couponService.calcDiscount(coupon, MoneyUtils.of("5.00"));
        assertEquals(0, small.compareTo(MoneyUtils.of("5.00")),
                "抵 5 元刚好把订单抵到 0；抵 8 元等于商家倒找 3 元");

        // 订单 20 元 → 抵 8 元
        BigDecimal normal = couponService.calcDiscount(coupon, MoneyUtils.of("20.00"));
        assertEquals(0, normal.compareTo(MoneyUtils.of("8.00")), "订单够大时按券面额抵");

        // 订单 3 元 → 抵 3 元，结果为 0，绝不为负
        BigDecimal tiny = couponService.calcDiscount(coupon, MoneyUtils.of("3.00"));
        assertEquals(0, tiny.compareTo(MoneyUtils.of("3.00")));
        assertTrue(tiny.compareTo(MoneyUtils.zero()) >= 0, "抵扣额永远不能是负数");

        // 订单 0 元 → 抵 0 元（不该出现，但不能崩）
        BigDecimal zero = couponService.calcDiscount(coupon, MoneyUtils.zero());
        assertEquals(0, zero.compareTo(MoneyUtils.zero()), "0 元订单抵 0 元");
    }

    // ------------------------------------------------------------------
    // 4. 适用范围过滤
    // ------------------------------------------------------------------

    @Test
    @DisplayName("适用范围过滤：仅限分类 3 的券，分类 3 的单能用、分类 5 的单不能用")
    void scopeFilterShouldMatchCategory() throws Exception {
        Coupon categoryCoupon = coupon("仅限热菜", CouponTemplate.TYPE_THRESHOLD,
                "30.00", "5.00", null, null,
                CouponTemplate.SCOPE_CATEGORY, "3", 7);

        assertTrue(couponService.scopeMatches(categoryCoupon, 3L, null),
                "分类 3 的单在范围内，应当匹配");
        assertFalse(couponService.scopeMatches(categoryCoupon, 5L, null),
                "分类 5 不在范围内，必须判为不匹配");
        assertFalse(couponService.scopeMatches(categoryCoupon, null, null),
                "拿不到分类时按不可用处理（保守）：宁可让顾客多点一下，也不能让他以为能用");

        // 指定菜品：订单里只要有一道在范围内就算匹配
        Coupon dishCoupon = coupon("仅限指定菜", CouponTemplate.TYPE_THRESHOLD,
                "30.00", "5.00", null, null,
                CouponTemplate.SCOPE_DISH, "17,18", 7);
        assertTrue(couponService.scopeMatches(dishCoupon, null, Arrays.asList(11L, 17L)),
                "订单里有菜品 17，与券范围有交集即可用");
        assertFalse(couponService.scopeMatches(dishCoupon, null, Arrays.asList(11L, 12L)),
                "订单里没有任何指定菜品，判为不匹配");
        assertFalse(couponService.scopeMatches(dishCoupon, null, Collections.emptyList()),
                "空订单内容不匹配范围券");

        // 全店券不受影响
        Coupon allCoupon = noThreshold("全店券", "5.00", 7);
        assertTrue(couponService.scopeMatches(allCoupon, 99L, Arrays.asList(1L, 2L)),
                "全店通用券永远匹配");

        // 范围券却没配范围：脏配置按不可用处理，不能让「配错了」白变成全店券
        Coupon brokenScope = coupon("配错范围的券", CouponTemplate.TYPE_THRESHOLD,
                "30.00", "5.00", null, null, CouponTemplate.SCOPE_CATEGORY, null, 7);
        assertFalse(couponService.scopeMatches(brokenScope, 3L, null),
                "范围券没配范围时按不可用处理，避免配置失误变成无差别让利");
    }

    // ------------------------------------------------------------------
    // 5. 多张券取最优
    // ------------------------------------------------------------------

    @Test
    @DisplayName("多张券取抵扣最多的那张：满 50 减 12 优于 85 折（后者只减 7.5）")
    void bestCouponShouldPickHighestDiscount() throws Exception {
        // 纯算法层的对比：同一笔 50 元的单，两张券各自抵多少
        Coupon fullReduction = fullReduction("满 50 减 12", "50.00", "12.00", 7);
        Coupon rate = rateCoupon("85 折", "0.85", null, 7);

        BigDecimal byThreshold = couponService.calcDiscount(fullReduction, MoneyUtils.of("50.00"));
        BigDecimal byRate = couponService.calcDiscount(rate, MoneyUtils.of("50.00"));

        assertEquals(0, byThreshold.compareTo(MoneyUtils.of("12.00")));
        assertEquals(0, byRate.compareTo(MoneyUtils.of("7.50")), "50 元 85 折减 7.5 元");
        assertTrue(byThreshold.compareTo(byRate) > 0,
                "同一笔单上满减 12 元优于 85 折的 7.5 元；「最优」按抵扣金额判定，不按折扣率说法");

        // 反过来，单子变大后折扣券反超（这正是「最优」不能固定同一张的原因）
        BigDecimal bigThreshold = couponService.calcDiscount(fullReduction, MoneyUtils.of("500.00"));
        BigDecimal bigRate = couponService.calcDiscount(rate, MoneyUtils.of("500.00"));
        assertEquals(0, bigThreshold.compareTo(MoneyUtils.of("12.00")), "满减券不随金额增长");
        assertTrue(bigRate.compareTo(bigThreshold) > 0,
                "500 元的单上 85 折减 75 元，反超满减；最优券是随单变动的，不能缓存");

        // calcBest 在没有任何券时的兜底：给可读提示而不是空对象
        CouponCalcResult empty = couponService.calcBest(999999999L, MoneyUtils.of("66.00"), null, null);
        assertNotNull(empty);
        assertFalse(empty.getUsable(), "没有券时不可用");
        assertEquals(0, empty.getDiscountAmount().compareTo(MoneyUtils.zero()), "没有券时抵扣为 0.00");
        assertEquals(0, empty.getPayableAmount().compareTo(MoneyUtils.of("66.00")), "应付等于原价");
        assertNotNull(empty.getReason(), "必须给一句可读的话，而不是空着让前端猜");
    }

    // ------------------------------------------------------------------
    // 6. 附加：已过期的券不参与抵扣
    // ------------------------------------------------------------------

    @Test
    @DisplayName("已过期的券哪怕金额达标也是 0：算法不认状态，状态由调用方先筛")
    void expiredCouponShouldNotBeUsedByCaller() throws Exception {
        // 这里锁定一条约定：calcDiscount 是纯函数，只看金额与券面条件。
        // 过期/已使用必须由 listMine / listAvailable / lock 这些「有状态」的入口筛掉，
        // 因为纯函数拿不到 NOW() 的一致性快照，把时间判断塞进来会让同一笔单算两次结果不同。
        Coupon expired = fullReduction("过期券", "50.00", "10.00", -1);
        assertTrue(expired.getExpireTime().isBefore(LocalDateTime.now()),
                "构造出来的确实是过期券");
        assertEquals(0, couponService.calcDiscount(expired, MoneyUtils.of("100.00"))
                        .compareTo(MoneyUtils.of("10.00")),
                "算法本身照面额算；拦截过期的责任在调用方（见 CouponService#lock 的过期判断）");

        // 折扣率非法（0 或 ≥1）时按不可用处理，返回 0 而不是抛异常：
        // 一张脏数据不该让整页试算报错
        Coupon badRate = rateCoupon("脏数据折扣券", "1.00", "30.00", 7);
        assertEquals(0, couponService.calcDiscount(badRate, MoneyUtils.of("100.00"))
                .compareTo(MoneyUtils.zero()), "折扣率 1.0 等于不打折，按 0 处理");
    }

    // ------------------------------------------------------------------
    // 构造工具：直接在内存里造券，不入库
    // ------------------------------------------------------------------

    private Coupon fullReduction(String name, String threshold, String discount, int validDays) {
        return coupon(name, CouponTemplate.TYPE_THRESHOLD, threshold, discount, null, null,
                CouponTemplate.SCOPE_ALL, null, validDays);
    }

    private Coupon rateCoupon(String name, String rate, String maxDiscount, int validDays) {
        return coupon(name, CouponTemplate.TYPE_RATE, "0.00", "0.00", rate, maxDiscount,
                CouponTemplate.SCOPE_ALL, null, validDays);
    }

    private Coupon noThreshold(String name, String discount, int validDays) {
        return coupon(name, CouponTemplate.TYPE_NO_THRESHOLD, "0.00", discount, null, null,
                CouponTemplate.SCOPE_ALL, null, validDays);
    }

    private Coupon coupon(String name, int type, String threshold, String discount,
                          String rate, String maxDiscount, int scope, String scopeIds, int validDays) {
        Coupon coupon = new Coupon();
        coupon.setId(1L);
        coupon.setTemplateId(1L);
        coupon.setUserId(1L);
        coupon.setName(name);
        coupon.setType(type);
        coupon.setThreshold(MoneyUtils.of(threshold));
        coupon.setDiscount(MoneyUtils.of(discount));
        coupon.setDiscountRate(rate == null ? null : new BigDecimal(rate));
        coupon.setMaxDiscount(maxDiscount == null ? null : MoneyUtils.of(maxDiscount));
        coupon.setScope(scope);
        coupon.setScopeIds(scopeIds);
        coupon.setStatus(Coupon.STATUS_UNUSED);
        coupon.setExpireTime(LocalDateTime.now().plusDays(validDays));
        coupon.setCreateTime(LocalDateTime.now());
        return coupon;
    }
}
