package com.yunshan.security;

/**
 * 三端受众：每端一套独立 audience + 独立签名密钥（红线：三端账号隔离）。
 */
public enum Audience {

    USER("user"),
    SHOP("shop"),
    ADMIN("admin");

    private final String value;

    Audience(String value) {
        this.value = value;
    }

    public String getValue() {
        return value;
    }

    public static Audience of(String value) {
        for (Audience audience : values()) {
            if (audience.value.equals(value)) {
                return audience;
            }
        }
        throw new IllegalArgumentException("未知受众: " + value);
    }
}
