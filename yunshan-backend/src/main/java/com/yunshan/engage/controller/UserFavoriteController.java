package com.yunshan.engage.controller;

import com.yunshan.common.interceptor.AuthInterceptor;
import com.yunshan.common.result.Result;
import com.yunshan.engage.dto.FavoriteDTO;
import com.yunshan.engage.service.FavoriteService;
import com.yunshan.engage.vo.FavoriteVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import javax.validation.Valid;
import java.util.List;
import java.util.Map;

/**
 * 顾客端收藏。
 *
 * <p>收藏/取消/切换三个动作都是<b>幂等</b>的（见 FavoriteService），
 * 所以前端可以放心地在按钮上直接绑这三个接口，不需要先查状态再决定调哪个。
 */
@RestController
@RequestMapping("/api/user/favorite")
public class UserFavoriteController {

    private final FavoriteService favoriteService;

    public UserFavoriteController(FavoriteService favoriteService) {
        this.favoriteService = favoriteService;
    }

    /** 收藏。重复收藏按幂等处理，仍返回 200。 */
    @PostMapping("/add")
    public Result<Boolean> add(@RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long userId,
                               @Valid @RequestBody FavoriteDTO dto) {
        boolean added = favoriteService.add(userId, dto.getTargetType(), dto.getTargetId());
        return Result.ok(added, added ? "已收藏" : "已经在收藏夹里了");
    }

    /** 取消收藏。本来没收藏也返回 200（目标状态已达成）。 */
    @PostMapping("/remove")
    public Result<Boolean> remove(@RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long userId,
                                  @Valid @RequestBody FavoriteDTO dto) {
        boolean removed = favoriteService.remove(userId, dto.getTargetType(), dto.getTargetId());
        return Result.ok(removed, removed ? "已取消收藏" : "本来就没有收藏");
    }

    /** 切换收藏，返回切换之后的状态（true = 现在是收藏）。 */
    @PostMapping("/toggle")
    public Result<Boolean> toggle(@RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long userId,
                                  @Valid @RequestBody FavoriteDTO dto) {
        boolean favorited = favoriteService.toggle(userId, dto.getTargetType(), dto.getTargetId());
        return Result.ok(favorited, favorited ? "已收藏" : "已取消收藏");
    }

    /** 我的收藏列表（带目标的名称/图片/价格/在售状态）。 */
    @GetMapping("/list")
    public Result<List<FavoriteVO>> list(@RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long userId) {
        return Result.ok(favoriteService.listMine(userId));
    }

    /**
     * 是否已收藏（详情页初始化用）。
     *
     * <p>返回 Map 而不是裸 boolean：前端拿 {@code data.favorited} 比
     * {@code data === true} 更好读，也给以后加字段（如收藏总数）留了位置。
     */
    @GetMapping("/check")
    public Result<Map<String, Object>> check(
            @RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long userId,
            @RequestParam Integer targetType,
            @RequestParam Long targetId) {
        boolean favorited = favoriteService.isFavorited(userId, targetType, targetId);
        Map<String, Object> data = new java.util.LinkedHashMap<>();
        data.put("favorited", favorited);
        return Result.ok(data);
    }
}
