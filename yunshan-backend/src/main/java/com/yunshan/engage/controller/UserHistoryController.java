package com.yunshan.engage.controller;

import com.yunshan.common.interceptor.AuthInterceptor;
import com.yunshan.common.result.Result;
import com.yunshan.engage.dto.BrowseDTO;
import com.yunshan.engage.service.BrowseHistoryService;
import com.yunshan.engage.vo.BrowseHistoryVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import javax.validation.Valid;
import java.util.List;

/**
 * 顾客端浏览历史。
 *
 * <p>上报接口是<b>埋点类</b>：前端进详情页就发一次，失败不影响主流程。
 * 所以它返回 {@code Result<Boolean>} 而且永远 200 —— 前端不必为它写错误处理。
 */
@RestController
@RequestMapping("/api/user/history")
public class UserHistoryController {

    private final BrowseHistoryService browseHistoryService;

    public UserHistoryController(BrowseHistoryService browseHistoryService) {
        this.browseHistoryService = browseHistoryService;
    }

    /** 上报一次浏览。同一目标只会刷新时间，不会新增记录。 */
    @PostMapping("/record")
    public Result<Boolean> record(@RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long userId,
                                  @Valid @RequestBody BrowseDTO dto) {
        browseHistoryService.record(userId, dto.getTargetType(), dto.getTargetId());
        return Result.ok(Boolean.TRUE);
    }

    /**
     * 最近浏览。
     *
     * @param limit 条数，默认 20、上限 100；非法值由 Service 规整，不报错
     */
    @GetMapping("/list")
    public Result<List<BrowseHistoryVO>> list(
            @RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long userId,
            @RequestParam(required = false, defaultValue = "20") Integer limit) {
        return Result.ok(browseHistoryService.listMine(userId, limit == null ? 20 : limit));
    }

    /** 清空浏览历史，返回清掉的条数。 */
    @PostMapping("/clear")
    public Result<Integer> clear(@RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long userId) {
        int cleared = browseHistoryService.clear(userId);
        return Result.ok(cleared, "已清空浏览历史");
    }
}
