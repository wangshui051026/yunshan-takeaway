package com.yunshan.common.util;

/**
 * 数据脱敏工具：日志、导出、客服视野统一走这里（红线：数据脱敏）。
 */
public final class MaskUtils {

    private MaskUtils() {
    }

    /** 手机号：138****8000。 */
    public static String maskPhone(String phone) {
        if (phone == null || phone.length() < 7) {
            return phone;
        }
        return phone.substring(0, 3) + "****" + phone.substring(phone.length() - 4);
    }

    /** 姓名：张*、张*丰。 */
    public static String maskName(String name) {
        if (name == null || name.isEmpty()) {
            return name;
        }
        if (name.length() == 1) {
            return name;
        }
        if (name.length() == 2) {
            return name.charAt(0) + "*";
        }
        return name.charAt(0) + "*" + name.charAt(name.length() - 1);
    }

    /** 地址：保留前 6 位，其余用 * 代替。 */
    public static String maskAddress(String address) {
        if (address == null || address.length() <= 6) {
            return address;
        }
        StringBuilder sb = new StringBuilder(address.substring(0, 6));
        for (int i = 6; i < address.length(); i++) {
            sb.append('*');
        }
        return sb.toString();
    }
}
