package com.yunshan.common.util;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * 金额工具：全项目金额只用 BigDecimal + 定点两位，禁止 float/double 参与计算（红线）。
 */
public final class MoneyUtils {

    public static final int SCALE = 2;
    public static final RoundingMode ROUNDING = RoundingMode.HALF_UP;

    private MoneyUtils() {
    }

    public static BigDecimal of(String value) {
        return new BigDecimal(value).setScale(SCALE, ROUNDING);
    }

    public static BigDecimal of(long value) {
        return BigDecimal.valueOf(value).setScale(SCALE, ROUNDING);
    }

    public static BigDecimal zero() {
        return BigDecimal.ZERO.setScale(SCALE, ROUNDING);
    }

    public static BigDecimal normalize(BigDecimal value) {
        return value == null ? zero() : value.setScale(SCALE, ROUNDING);
    }

    /** 单价 × 数量，结果定点两位。 */
    public static BigDecimal multiply(BigDecimal unitPrice, int quantity) {
        if (quantity < 0) {
            throw new IllegalArgumentException("数量不能为负");
        }
        return normalize(normalize(unitPrice).multiply(BigDecimal.valueOf(quantity)));
    }

    public static BigDecimal add(BigDecimal a, BigDecimal b) {
        return normalize(normalize(a).add(normalize(b)));
    }

    public static BigDecimal subtract(BigDecimal a, BigDecimal b) {
        return normalize(normalize(a).subtract(normalize(b)));
    }

    /** 金额相等比较，必须用 compareTo 而不是 equals（scale 不同 equals 会为 false）。 */
    public static boolean sameAmount(BigDecimal a, BigDecimal b) {
        return normalize(a).compareTo(normalize(b)) == 0;
    }

    public static String format(BigDecimal value) {
        return normalize(value).toPlainString();
    }
}
