package com.yunshan.common.util;

import com.yunshan.common.exception.BusinessException;
import com.yunshan.common.result.ErrorCode;

/**
 * 游标分页工具的编解码。
 *
 * <p>游标对外是一串不透明字符串（这里用自增 id 的 Base64URL），
 * 前端不该解析它 —— 一旦前端开始「理解」游标格式，改内部实现就成了破坏性变更。
 *
 * <p><b>为什么用 id 而不是「时间 + id」</b>：一开始想用订单时间做游标，
 * 但 `orders.order_time` 是秒精度 `datetime`，而 JDBC 声明
 * {@code serverTimezone=Asia/Shanghai}。当 MySQL 容器跑在 UTC（CI 的默认情况）时，
 * 写入与读出的时区解释不一致会让时间值漂移，等值比较失效 ——
 * 实测 CI 上同一秒的记录在翻页时必重复，本地因 MySQL 与 JVM 同为 +08:00 而零漂移，
 * 属于「只在 CI 暴露」的隐蔽缺陷。
 *
 * <p>自增主键天生单调递增且与排序方向一致（新单 id 更大），
 * {@code id < cursorId} 一个条件就够，不依赖任何精度或时区。
 *
 * <p><b>改动前提</b>：如果将来换成分布式 id（雪花算法），单调性需要重新确认，
 * 或者改回「时间 + id」双字段并在 SQL 里做时区无关的比较。
 */
public final class CursorUtils {

    /** 单页上限：再大就失去分页意义，还会拖慢查询。 */
    public static final int MAX_PAGE_SIZE = 100;
    public static final int DEFAULT_PAGE_SIZE = 20;

    private CursorUtils() {
    }

    /** 编码游标：把这一页最后一条的 id 编成不透明串。 */
    public static String encode(long id) {
        String raw = String.valueOf(id);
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
            return new Cursor(Long.parseLong(raw.trim()));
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

    /** 解码后的游标内容：只有 id。 */
    public static final class Cursor {
        private final long id;

        public Cursor(long id) {
            this.id = id;
        }

        public long getId() {
            return id;
        }
    }
}
