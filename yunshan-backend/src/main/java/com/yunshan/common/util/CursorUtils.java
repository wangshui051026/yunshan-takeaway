package com.yunshan.common.util;

import com.yunshan.common.exception.BusinessException;
import com.yunshan.common.result.ErrorCode;

/**
 * 游标分页工具的编解码。
 *
 * <p>游标对外是一串不透明字符串（这里用 {@code 时间戳_订单id} 的 Base64URL），
 * 前端不该解析它 —— 一旦前端开始「理解」游标格式，改内部实现就成了破坏性变更。
 *
 * <p>做成 Base64URL 而不是直接暴露 {@code 1764..._42}：既防止前端拼游标，
 * 也避免有人拿它当参数乱传。解码失败一律当「无效游标」拒绝，不静默从头开始
 * —— 悄悄回到第一页会让用户以为翻页丢了数据。
 */
public final class CursorUtils {

    /** 单页上限：再大就失去分页意义，还会拖慢查询。 */
    public static final int MAX_PAGE_SIZE = 100;
    public static final int DEFAULT_PAGE_SIZE = 20;

    private CursorUtils() {
    }

    /**
     * 编码游标。
     *
     * <p><b>时间必须截断到秒</b>：`orders.order_time` 是 MySQL `datetime`（秒精度，无小数位）。
     * 如果这里存毫秒，翻页时的比较会变成「11:10:44.123 < 11:10:44」→ 假，
     * 于是同一秒内的后续记录被整段跳过或重复（实测在 CI 上必现，本地因数据时间戳
     * 恰好不同而偶发）。让游标精度与列精度一致，比较才可靠。
     *
     * @param orderTimeMs 这一页最后一条的 order_time（毫秒值，内部会截断到秒）
     * @param id          这一页最后一条的 id（同一秒内可能有多个）
     */
    public static String encode(long orderTimeMs, long id) {
        long seconds = orderTimeMs / 1000L;
        String raw = seconds + "_" + id;
        return java.util.Base64.getUrlEncoder().withoutPadding()
                .encodeToString(raw.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    /** 解码游标；格式不对就抛 400，别让脏游标变成「神秘的少数据」。 */
    public static Cursor decode(String cursor) {
        if (cursor == null || cursor.trim().isEmpty()) {
            return null;
        }
        try {
            String raw = new String(java.util.Base64.getUrlDecoder().decode(cursor.trim()),
                    java.nio.charset.StandardCharsets.UTF_8);
            int sep = raw.lastIndexOf('_');
            if (sep <= 0) {
                throw new IllegalArgumentException("no separator");
            }
            long time = Long.parseLong(raw.substring(0, sep));
            long id = Long.parseLong(raw.substring(sep + 1));
            return new Cursor(time, id);
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "翻页参数已失效，请刷新列表");
        }
    }

    /** 规整每页条数：不传给默认值，超上限直接砍到上限（不报错，列表页不值得为这个弹框）。 */
    public static int normalizeSize(Integer size) {
        if (size == null || size < 1) {
            return DEFAULT_PAGE_SIZE;
        }
        return Math.min(size, MAX_PAGE_SIZE);
    }

    /**
     * 解码后的游标内容。
     *
     * <p>时间是<b>秒</b>而不是毫秒：与 `orders.order_time` 的 datetime 列精度一致。
     * 字段名带 Sec 是为了防止后来的人按毫秒去用 —— 这个精度差曾导致 CI 上翻页重复。
     */
    public static final class Cursor {
        private final long orderTimeSec;
        private final long id;

        public Cursor(long orderTimeSec, long id) {
            this.orderTimeSec = orderTimeSec;
            this.id = id;
        }

        public long getOrderTimeSec() {
            return orderTimeSec;
        }

        public long getId() {
            return id;
        }

        /** 转成 java.sql.Timestamp，供 SQL 条件使用。 */
        public java.sql.Timestamp asTimestamp() {
            // 秒精度：与 orders.order_time 的 datetime 列一致。
            // 用毫秒会与列值做不相等比较，导致同一秒的记录被跳过（CI 上实测必现）。
            return new java.sql.Timestamp(orderTimeSec * 1000L);
        }
    }
}
