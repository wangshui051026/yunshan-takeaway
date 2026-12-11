package com.yunshan.delivery.controller;

import com.yunshan.common.interceptor.AuthInterceptor;
import com.yunshan.common.result.Result;
import com.yunshan.delivery.dto.RiderDTO;
import com.yunshan.delivery.service.RiderService;
import com.yunshan.delivery.vo.RiderRankVO;
import com.yunshan.delivery.vo.RiderVO;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import javax.validation.Valid;
import java.util.List;

/**
 * 商家端骑手管理：花名册 CRUD、可接单列表、上下线、排行榜。
 *
 * <p><b>为什么和配送单拆成两个 Controller</b>：{@code /rider} 管「人」，
 * {@code /delivery} 管「单」。混在一个类里，前端要调「骑手排行」就得
 * import 一个叫「配送」的接口文件，命名和语义都对不上。
 *
 * <p><b>路径前缀必须是 {@code /api/shop/}</b>：{@code AuthInterceptor} 按前缀
 * 判定受众，写错前缀等于这道接口没有鉴权（后端规约第六节）。
 *
 * <p><b>当前操作人（{@code userId}）这里不落库</b>：{@code rider} 表没有
 * create_user 列，硬塞一个参数进来却没地方存，只会让签名看起来像记了账。
 * 谁改的骑手名册由 {@code ShopAuditAspect} 记在 operation_log 里 ——
 * 那才是审计的正确位置，不散在业务表上。
 */
@RestController
@RequestMapping("/api/shop/rider")
public class ShopRiderController {

    private final RiderService riderService;

    public ShopRiderController(RiderService riderService) {
        this.riderService = riderService;
    }

    /** 花名册：在线优先，再看谁比较闲。 */
    @GetMapping("/list")
    public Result<List<RiderVO>> list() {
        return Result.ok(riderService.list());
    }

    /** 可接单骑手（在线且手上不足 5 单），派单下拉框用它。 */
    @GetMapping("/available")
    public Result<List<RiderVO>> available() {
        return Result.ok(riderService.listAvailable());
    }

    /** 骑手排行榜（按今日完成单数）。 */
    @GetMapping("/rank")
    public Result<List<RiderRankVO>> rank() {
        return Result.ok(riderService.rank());
    }

    @GetMapping("/{id}")
    public Result<RiderVO> detail(@PathVariable Long id) {
        return Result.ok(riderService.detail(id));
    }

    @PostMapping
    public Result<RiderVO> create(@RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long userId,
                                  @Valid @RequestBody RiderDTO dto) {
        return Result.ok(riderService.create(dto), "骑手已添加");
    }

    @PutMapping("/{id}")
    public Result<RiderVO> update(@RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long userId,
                                  @PathVariable Long id,
                                  @Valid @RequestBody RiderDTO dto) {
        return Result.ok(riderService.update(id, dto), "骑手信息已更新");
    }

    /**
     * 上下线（1 上线 / 3 离线）。
     *
     * <p>用 {@code @RequestParam} 而不是请求体：这是个单值开关动作，
     * 前端一行 {@code post(`/status?value=${v}`)} 就能调，不需要拼 JSON。
     */
    @PostMapping("/{id}/status")
    public Result<RiderVO> setStatus(@RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long userId,
                                     @PathVariable Long id,
                                     @RequestParam("value") Integer value) {
        RiderVO vo = riderService.setStatus(id, value);
        return Result.ok(vo, value != null && value == 3 ? "已下线" : "已上线");
    }

    /** 删除骑手：有在手单会被拒（原因见 RiderService.delete 的注释）。 */
    @DeleteMapping("/{id}")
    public Result<Void> delete(@RequestAttribute(AuthInterceptor.ATTR_USER_ID) Long userId,
                               @PathVariable Long id) {
        riderService.delete(id);
        return Result.ok(null, "骑手已删除");
    }
}
