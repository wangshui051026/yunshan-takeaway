package com.yunshan.member.service;

import com.yunshan.common.exception.BusinessException;
import com.yunshan.common.result.ErrorCode;
import com.yunshan.common.util.MaskUtils;
import com.yunshan.member.entity.MemberLevelRule;
import com.yunshan.member.entity.UserPoints;
import com.yunshan.member.mapper.UserPointsMapper;
import com.yunshan.member.vo.PointsAccountVO;
import com.yunshan.member.vo.PointsLogVO;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 商家端会员视图：会员列表（可按等级筛选、按积分排序）、单个会员详情。
 *
 * <p><b>为什么单独一个 Service 而不是直接用 {@code PointsService}</b>：
 * 商家端要的字段和顾客端不一样 —— 顾客端看「我离下一级还差多少」，
 * 商家端看「这个人消费能力如何、手机号是多少（脱敏）」。
 * 把两套诉求塞进一个类，最后一定会出现「顾客端 VO 里莫名多了一个手机号字段」
 * 这种越权泄露。
 *
 * <p><b>手机号必须脱敏</b>：商家能看会员列表是为了做运营（谁是大客户），
 * 不是为了拿到客户手机号去群发短信。脱敏统一走 {@code MaskUtils}，
 * 不在 SQL 里做 —— 脱敏规则只能有一处。
 *
 * <p><b>列表组装时档位只查一次</b>：50 个会员各查一遍 5 行规则就是 50 次多余查询，
 * 而且等级名的算法会出现两份实现。这里把规则快照取一次、循环里复用。
 */
@Service
public class ShopMemberService {

    /** 会员列表一次最多返回多少行（商家看的是 Top 榜，不做全量导出）。 */
    private static final int MAX_LIST_SIZE = 200;
    private static final int DEFAULT_LIST_SIZE = 50;
    /** 详情页默认带多少条流水。 */
    private static final int DEFAULT_LOG_LIMIT = 20;

    private final UserPointsMapper userPointsMapper;
    private final PointsService pointsService;
    private final MemberLevelService memberLevelService;

    public ShopMemberService(UserPointsMapper userPointsMapper,
                             PointsService pointsService,
                             MemberLevelService memberLevelService) {
        this.userPointsMapper = userPointsMapper;
        this.pointsService = pointsService;
        this.memberLevelService = memberLevelService;
    }

    /**
     * 会员列表。
     *
     * <p>两种排序口径（由 {@code sort} 决定）：
     * <ul>
     *   <li>{@code totalEarned}（默认）：按累计积分降序 —— 这是「谁是老客户」；
     *       用累计而不是余额，因为余额会被兑换行为干扰，看不出真实贡献。</li>
     *   <li>{@code level}：按等级降序，同等级内再按累计积分 —— 这是「会员分层」。</li>
     * </ul>
     * 非法 sort 值一律回落默认排序，不报错（列表筛选参数不该让页面白屏，
     * 跟商家订单列表的处理口径一致）。
     */
    public List<PointsAccountVO> list(String sort, Integer level, Integer size) {
        String sortKey = (sort == null || sort.trim().isEmpty()) ? "totalEarned" : sort.trim();
        // 只有明确传 level 才按等级排；其余（含非法值）一律按累计积分，列表不因筛错参数白屏
        String orderBy = "level".equals(sortKey) ? "level" : "totalEarned";
        int limit = normalizeSize(size);

        List<PointsAccountVO> rows = userPointsMapper.selectMemberList(level, orderBy, limit);
        // 规则只取一次，循环里复用（避免 N+1 与「两套等级名算法」）
        List<MemberLevelRule> rules = memberLevelService.snapshot();

        List<PointsAccountVO> result = new ArrayList<>(rows.size());
        for (PointsAccountVO row : rows) {
            result.add(enrich(row, rules));
        }
        return result;
    }

    /**
     * 某个会员的积分详情：账户总览 + 最近流水。
     *
     * <p>一次返回两块，是因为商家点开一个会员时这两块总是一起看
     * （「他有 3000 分」+「这 3000 分怎么来的」）。分两次请求只会让页面闪两下。
     */
    public Map<String, Object> detail(Long userId, Integer logLimit) {
        if (userId == null) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "请指定要查看的会员");
        }
        // getAccount 会顺手初始化账户（商家点开一个从没下过单的用户也不该看到 500）
        PointsAccountVO account = pointsService.getAccount(userId);
        PointsAccountVO listed = userPointsMapper.selectMemberByUserId(userId);
        if (listed != null) {
            account.setNickname(listed.getNickname());
            account.setPhone(MaskUtils.maskPhone(listed.getPhone()));
        }
        int limit = logLimit == null || logLimit <= 0 ? DEFAULT_LOG_LIMIT : logLimit;
        List<PointsLogVO> logs = pointsService.listLogs(userId, limit);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("account", account);
        result.put("logs", logs);
        return result;
    }

    /** 用等级规则补齐展示字段（等级名/折扣/倍率/进度），并脱敏手机号。 */
    private PointsAccountVO enrich(PointsAccountVO row, List<MemberLevelRule> rules) {
        UserPoints account = new UserPoints();
        account.setUserId(row.getUserId());
        account.setBalance(row.getBalance());
        account.setTotalEarned(row.getTotalEarned());
        account.setLevel(row.getLevel());

        // 进度/等级名/折扣统一由 PointsService 的组装逻辑给出，商家端不自己算
        PointsAccountVO full = pointsService.buildAccountVO(account, rules);
        full.setNickname(row.getNickname());
        full.setPhone(MaskUtils.maskPhone(row.getPhone()));
        return full;
    }

    private int normalizeSize(Integer size) {
        if (size == null || size <= 0) {
            return DEFAULT_LIST_SIZE;
        }
        return Math.min(size, MAX_LIST_SIZE);
    }
}
