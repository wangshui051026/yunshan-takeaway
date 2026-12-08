package com.yunshan.common.vo;

import lombok.Data;

import java.util.List;

/**
 * 游标分页结果。
 *
 * <p><b>为什么不用 offset 分页</b>：订单是持续新增的流水，用 {@code LIMIT offset, size}
 * 时新单插进来会把后面的记录整体后移 —— 翻到第 2 页会看到第 1 页已经看过的单，
 * 甚至漏单。游标（`order_time < 上一页最后一条的时间`）不受插入影响，这是对流水表唯一正确的做法。
 *
 * <p>游标取「时间 + id」两个字段：同一秒内可能有多笔单，只按时间会在边界处卡住。
 */
@Data
public class CursorPage<T> {

    /** 当前页数据。 */
    private List<T> items;

    /**
     * 下一页游标；{@code null} 表示没有更多了。
     * <p>格式由各 Service 自己定义（这里只做透传），前端原样带回来即可。
     */
    private String nextCursor;

    /** 是否还有更多。前端据此决定要不要显示「加载更多」。 */
    private boolean hasMore;

    public CursorPage() {
    }

    public CursorPage(List<T> items, String nextCursor, boolean hasMore) {
        this.items = items;
        this.nextCursor = nextCursor;
        this.hasMore = hasMore;
    }

    public static <T> CursorPage<T> empty() {
        return new CursorPage<>(java.util.Collections.emptyList(), null, false);
    }
}
