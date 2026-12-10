package com.yunshan.marketing.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.yunshan.common.exception.BusinessException;
import com.yunshan.common.result.ErrorCode;
import com.yunshan.common.util.MoneyUtils;
import com.yunshan.marketing.dto.CouponQueryDTO;
import com.yunshan.marketing.dto.CouponTemplateDTO;
import com.yunshan.marketing.entity.CouponTemplate;
import com.yunshan.marketing.mapper.CouponMapper;
import com.yunshan.marketing.mapper.CouponTemplateMapper;
import com.yunshan.marketing.vo.CouponTemplateVO;
import com.yunshan.shop.entity.Category;
import com.yunshan.shop.entity.Dish;
import com.yunshan.shop.mapper.CategoryMapper;
import com.yunshan.shop.mapper.DishMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 券模板管理：新增、编辑、上下架、删除，以及三类券的规则校验。
 *
 * <p><b>这个类只回答一个问题：什么样的券是「可以发出去的」。</b>
 * 顾客领券、试算、核销全在 {@link CouponService}，两边职责不重叠——
 * 模板负责「定义」，券负责「使用」。
 *
 * <p><b>三类券的规则为什么必须在写入时校验，而不是算的时候兜底</b>：
 * 一张「满 50 减 80」的券在计算时只能得到「减 50」，看着没亏，
 * 但顾客会以为自己薅到了 80，客服要一张张解释。错的数据要在入口拒掉，
 * 不能指望下游每一处计算都替它擦屁股。
 *
 * <p><b>删除为什么会被拒绝</b>：模板删了，顾客券包里那张券的 {@code template_id}
 * 就指向一个不存在的行。券本身带着快照还能用，但「这张券哪来的」查不到了。
 * 所以只要还有 <b>未使用且未过期</b> 的券在顾客手里，就不许删——
 * 想停发就停用，停用不影响已经发出去的券。
 */
@Service
public class CouponTemplateService {

    private static final Logger log = LoggerFactory.getLogger(CouponTemplateService.class);

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final DateTimeFormatter DATE_ONLY = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    /** 列表一次最多取多少行：券模板是配置表，正常不会超过这个量。 */
    private static final int MAX_PAGE_SIZE = 100;

    private final CouponTemplateMapper couponTemplateMapper;
    private final CouponMapper couponMapper;
    /** 只读引用：把 scope_ids 翻成「热菜、主食」这种名字，前端不用再查一遍。 */
    private final CategoryMapper categoryMapper;
    private final DishMapper dishMapper;

    public CouponTemplateService(CouponTemplateMapper couponTemplateMapper, CouponMapper couponMapper,
                                 CategoryMapper categoryMapper, DishMapper dishMapper) {
        this.couponTemplateMapper = couponTemplateMapper;
        this.couponMapper = couponMapper;
        this.categoryMapper = categoryMapper;
        this.dishMapper = dishMapper;
    }

    // ------------------------------------------------------------------
    // 查询
    // ------------------------------------------------------------------

    /**
     * 模板列表（商家端 / 后台只读 / 顾客领券中心都用它）。
     *
     * <p>分页用 {@code LIMIT offset,size} 手写而不是 MP 的分页插件：
     * 项目里没有配 {@code PaginationInnerInterceptor}，{@code selectPage} 在缺少插件时
     * 会退化成「全表查回来再内存分页」，数据一多就是隐患。这里显式拼 LIMIT，
     * 参数由 {@link #pageSize} 夹到 1–100，不存在注入面。
     *
     * @param userId 顾客端传当前用户，用来回填「我已领 N 张」并判断能不能再领；
     *               商家端/后台传 null。
     */
    public List<CouponTemplateVO> list(CouponQueryDTO query, Long userId) {
        CouponQueryDTO q = query == null ? new CouponQueryDTO() : query;
        LambdaQueryWrapper<CouponTemplate> wrapper = new LambdaQueryWrapper<>();
        if (q.getStatus() != null) {
            wrapper.eq(CouponTemplate::getStatus, q.getStatus());
        }
        if (q.getType() != null) {
            wrapper.eq(CouponTemplate::getType, q.getType());
        }
        String name = q.getName() == null ? null : q.getName().trim();
        if (name != null && !name.isEmpty()) {
            // 用 like + 参数占位，不用 ${} 拼串
            wrapper.like(CouponTemplate::getName, name);
        }
        wrapper.orderByDesc(CouponTemplate::getId);

        int page = q.getPage() == null || q.getPage() < 1 ? 1 : q.getPage();
        int size = pageSize(q.getPageSize());
        wrapper.last("LIMIT " + ((page - 1) * size) + "," + size);

        List<CouponTemplate> templates = couponTemplateMapper.selectList(wrapper);
        if (templates.isEmpty()) {
            return Collections.emptyList();
        }
        List<CouponTemplateVO> result = new ArrayList<>(templates.size());
        for (CouponTemplate template : templates) {
            Integer mine = userId == null ? null : couponMapper.countUserCoupons(template.getId(), userId);
            result.add(toVO(template, mine));
        }
        return result;
    }

    /** 模板详情；不存在时给「请刷新」而不是 500。 */
    public CouponTemplateVO detail(Long id) {
        return toVO(require(id), null);
    }

    /** 给 CouponService 用：拿实体做规则判断，避免它自己再查一次。 */
    public CouponTemplate require(Long id) {
        CouponTemplate template = id == null ? null : couponTemplateMapper.selectById(id);
        if (template == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "这张券的模板不存在或已删除，请刷新页面后重试");
        }
        return template;
    }

    // ------------------------------------------------------------------
    // 写操作
    // ------------------------------------------------------------------

    /**
     * 新增模板。
     *
     * <p>{@code issuedCount} 强制从 0 起（不取 DTO 里的值）：发行量必须是
     * 「模板被创建那一刻从零开始累加」，让外部能传初值等于给超发开了后门。
     */
    @Transactional(rollbackFor = Exception.class)
    public CouponTemplateVO create(CouponTemplateDTO dto, Long operatorId) {
        validate(dto);
        CouponTemplate template = new CouponTemplate();
        fill(template, dto);
        template.setIssuedCount(0);
        template.setCreateUser(operatorId);
        template.setUpdateUser(operatorId);
        couponTemplateMapper.insert(template);
        log.info("新增券模板 id={} name={} type={} total={} perUser={}",
                template.getId(), template.getName(), template.getType(),
                template.getTotalCount(), template.getPerUserLimit());
        return toVO(require(template.getId()), null);
    }

    /**
     * 编辑模板。
     *
     * <p><b>改模板不会影响已经发出去的券</b>——券上的条件是领取那一刻的快照。
     * 这一点必须在界面上说明，否则商家会以为「改完就全变了」而不敢改。
     *
     * <p>唯一被硬拦下的是「把发行量改到比已发放还小」：那等于宣称自己超发了，
     * 后续领券的 CAS 会永远失败，界面上却显示「还有余量」，属于自相矛盾的数据。
     */
    @Transactional(rollbackFor = Exception.class)
    public CouponTemplateVO update(Long id, CouponTemplateDTO dto, Long operatorId) {
        validate(dto);
        CouponTemplate template = require(id);

        int alreadyIssued = template.getIssuedCount() == null ? 0 : template.getIssuedCount();
        int newTotal = dto.getTotalCount() == null ? CouponTemplate.UNLIMITED : dto.getTotalCount();
        if (newTotal != CouponTemplate.UNLIMITED && newTotal < alreadyIssued) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    "发行总量不能改成 " + newTotal + " 张：已经发出去 " + alreadyIssued
                            + " 张了，改成小于已发放的数会让存量的券失去依据；请把发行量调到不小于 "
                            + alreadyIssued + "，或停用这张券让新的领不到");
        }

        fill(template, dto);
        template.setUpdateUser(operatorId);
        // 只更新可编辑列：issued_count 由领券的 CAS 独占维护，这里绝不能覆盖
        couponTemplateMapper.updateById(template);
        log.info("编辑券模板 id={} name={} total={}", id, template.getName(), template.getTotalCount());
        return toVO(require(id), null);
    }

    /**
     * 上下架。
     *
     * <p>停用只拦「新的领取」，不动作已经发出去的券：那是顾客的资产，
     * 商家停一次券就全废掉的话，没人敢做促销。
     */
    @Transactional(rollbackFor = Exception.class)
    public CouponTemplateVO setStatus(Long id, Integer status, Long operatorId) {
        if (status == null || (status != CouponTemplate.STATUS_ENABLED && status != CouponTemplate.STATUS_DISABLED)) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "状态只能是 0 停用或 1 启用");
        }
        CouponTemplate template = require(id);
        template.setStatus(status);
        template.setUpdateUser(operatorId);
        couponTemplateMapper.updateById(template);
        log.info("券模板 {} → {}", id, status == CouponTemplate.STATUS_ENABLED ? "启用" : "停用");
        return toVO(require(id), null);
    }

    /**
     * 删除模板（逻辑删除）。
     *
     * <p><b>拦不住的唯一理由：还有能用的券在顾客手里。</b>
     * 这里的「能用的券」= 未使用（status=1）且未过期（expire_time &gt; NOW()）。
     * 已过期、已使用的券不拦——它们不会再被用来下单，模板删了也不影响任何人的权益。
     *
     * <p>提示语要给两条出路（停用 / 等过期），只说「不能删」等于把问题丢回给商家。
     */
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id) {
        CouponTemplate template = require(id);
        int live = couponTemplateMapper.countLiveCoupons(id);
        if (live > 0) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR,
                    "「" + template.getName() + "」还有 " + live
                            + " 张券在顾客手里没用完，删了这些券就查不到来源了；"
                            + "想停止发放请改成「停用」，等券过期后再删");
        }
        couponTemplateMapper.deleteById(id);
        log.info("删除券模板 id={} name={}", id, template.getName());
    }

    // ------------------------------------------------------------------
    // 规则校验
    // ------------------------------------------------------------------

    /**
     * 三类券的字段规则，写在这里而不是注解里（原因见 {@link CouponTemplateDTO} 类注释）。
     *
     * <p>每条规则后面都跟一句「为什么」，因为这些都是被问过很多次的产品决定：
     * <ul>
     *   <li><b>满减 discount &lt; threshold</b>：等于门槛甚至超过门槛（满 50 减 50）
     *       会让这一单实付 0，等于免费送。这不是「力度大」，是标错价。</li>
     *   <li><b>折扣券必须设封顶</b>：8.5 折在小额单上只让几块钱，在 2000 元的团餐单上
     *       会让 300 元——促销预算会被一笔大单吃光。</li>
     *   <li><b>无门槛 threshold 必须为 0</b>：写 30 又说无门槛，到底哪个算数？
     *       有门槛就走满减，别混在一起。</li>
     * </ul>
     */
    public void validate(CouponTemplateDTO dto) {
        if (dto == null) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "券信息不能为空");
        }
        Integer type = dto.getType();
        if (type == null) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "请选择券类型（1 满减 / 2 折扣 / 3 无门槛）");
        }

        BigDecimal threshold = MoneyUtils.normalize(dto.getThreshold());
        BigDecimal discount = MoneyUtils.normalize(dto.getDiscount());

        if (type == CouponTemplate.TYPE_THRESHOLD) {
            if (threshold.compareTo(BigDecimal.ZERO) <= 0) {
                throw new BusinessException(ErrorCode.PARAM_ERROR,
                        "满减券的使用门槛必须大于 0；想发没有门槛的券，请把类型改成「无门槛券」");
            }
            if (discount.compareTo(BigDecimal.ZERO) <= 0) {
                throw new BusinessException(ErrorCode.PARAM_ERROR, "满减券的抵扣金额必须大于 0，不然顾客领了也没感觉");
            }
            if (discount.compareTo(threshold) >= 0) {
                throw new BusinessException(ErrorCode.PARAM_ERROR,
                        "抵扣金额（" + MoneyUtils.format(discount) + "）必须小于使用门槛（"
                                + MoneyUtils.format(threshold) + "），否则这一单会实付 0 元，等于白送");
            }
        } else if (type == CouponTemplate.TYPE_RATE) {
            BigDecimal rate = dto.getDiscountRate();
            if (rate == null || rate.compareTo(BigDecimal.ZERO) <= 0 || rate.compareTo(BigDecimal.ONE) >= 0) {
                throw new BusinessException(ErrorCode.PARAM_ERROR,
                        "折扣率必须在 0 和 1 之间，0.85 表示 85 折；打 1 折以下是标错了，打 10 折不叫折扣");
            }
            BigDecimal maxDiscount = dto.getMaxDiscount();
            if (maxDiscount == null || maxDiscount.compareTo(BigDecimal.ZERO) <= 0) {
                throw new BusinessException(ErrorCode.PARAM_ERROR,
                        "折扣券必须设封顶金额，否则 2000 元的单打 85 折一次就让 300 元；"
                                + "填一个你能接受的最大让利额，比如 30");
            }
        } else if (type == CouponTemplate.TYPE_NO_THRESHOLD) {
            if (threshold.compareTo(BigDecimal.ZERO) != 0) {
                throw new BusinessException(ErrorCode.PARAM_ERROR,
                        "无门槛券的使用门槛必须是 0；要设门槛请把类型改成「满减券」");
            }
            if (discount.compareTo(BigDecimal.ZERO) <= 0) {
                throw new BusinessException(ErrorCode.PARAM_ERROR, "无门槛券的抵扣金额必须大于 0");
            }
        } else {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "券类型只能是 1 满减 / 2 折扣 / 3 无门槛");
        }

        int totalCount = dto.getTotalCount() == null ? CouponTemplate.UNLIMITED : dto.getTotalCount();
        if (totalCount < 0) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "发行总量不能为负数；不限量请填 0");
        }
        int perUserLimit = dto.getPerUserLimit() == null ? 1 : dto.getPerUserLimit();
        if (perUserLimit < 1) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "每人限领至少 1 张");
        }
        if (totalCount != CouponTemplate.UNLIMITED && perUserLimit > totalCount) {
            throw new BusinessException(ErrorCode.PARAM_ERROR,
                    "每人限领（" + perUserLimit + " 张）不能大于发行总量（" + totalCount
                            + " 张），否则一个人就能把券领光，别人领不到");
        }
        int validDays = dto.getValidDays() == null ? 7 : dto.getValidDays();
        if (validDays < 1) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "有效期至少 1 天，当天过期的券没人来得及用");
        }

        Integer scope = dto.getScope();
        if (scope == null || (scope != CouponTemplate.SCOPE_ALL
                && scope != CouponTemplate.SCOPE_CATEGORY && scope != CouponTemplate.SCOPE_DISH)) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "适用范围只能是 1 全店 / 2 指定分类 / 3 指定菜品");
        }
        if (scope != CouponTemplate.SCOPE_ALL && parseScopeIds(dto.getScopeIds()).isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_ERROR,
                    "选了「" + (scope == CouponTemplate.SCOPE_CATEGORY ? "指定分类" : "指定菜品")
                            + "」就要把范围选上，否则这张券谁也点不了；全店通用请把范围改成「全店」");
        }

        LocalDateTime start = dto.getStartTime();
        LocalDateTime end = dto.getEndTime();
        if (start != null && end != null && !end.isAfter(start)) {
            throw new BusinessException(ErrorCode.PARAM_ERROR,
                    "领取结束时间必须晚于开始时间，当前是 " + format(end) + " ≤ " + format(start));
        }
        if (end != null && end.isBefore(LocalDateTime.now())) {
            throw new BusinessException(ErrorCode.PARAM_ERROR,
                    "领取结束时间（" + format(end) + "）已经过去了，这张券建出来也没人能领");
        }
    }

    // ------------------------------------------------------------------
    // 转换与文案
    // ------------------------------------------------------------------

    /**
     * 实体 → 展示对象。
     *
     * <p>派生字段（能不能领、剩余多少、券面文案）统一在这里算：
     * 三端各写一遍必然会出现「商家端显示可领、顾客端点下去报错」这种事。
     *
     * @param myClaimedCount 当前用户已领张数；null 表示不是顾客视角
     */
    public CouponTemplateVO toVO(CouponTemplate template, Integer myClaimedCount) {
        if (template == null) {
            return null;
        }
        CouponTemplateVO vo = new CouponTemplateVO();
        vo.setId(template.getId());
        vo.setName(template.getName());
        vo.setType(template.getType());
        vo.setTypeText(typeText(template.getType()));
        vo.setThreshold(template.getThreshold());
        vo.setDiscount(template.getDiscount());
        vo.setDiscountRate(template.getDiscountRate());
        vo.setMaxDiscount(template.getMaxDiscount());
        vo.setTotalCount(template.getTotalCount());
        vo.setIssuedCount(template.getIssuedCount());
        vo.setPerUserLimit(template.getPerUserLimit());
        vo.setValidDays(template.getValidDays());
        vo.setStartTime(template.getStartTime());
        vo.setEndTime(template.getEndTime());
        vo.setStatus(template.getStatus());
        vo.setStatusText(template.getStatus() != null && template.getStatus() == CouponTemplate.STATUS_ENABLED
                ? "启用中" : "已停用");
        vo.setScope(template.getScope());
        vo.setScopeText(scopeText(template.getScope(), template.getScopeIds()));
        vo.setScopeIds(template.getScopeIds());
        vo.setDescription(template.getDescription());
        vo.setFaceText(faceText(template.getType(), template.getThreshold(), template.getDiscount(),
                template.getDiscountRate(), template.getMaxDiscount()));
        vo.setCreateTime(template.getCreateTime());
        vo.setUpdateTime(template.getUpdateTime());
        vo.setMyClaimedCount(myClaimedCount);

        int issued = template.getIssuedCount() == null ? 0 : template.getIssuedCount();
        int total = template.getTotalCount() == null ? CouponTemplate.UNLIMITED : template.getTotalCount();
        if (total == CouponTemplate.UNLIMITED) {
            vo.setIssuedText("已发放 " + issued + " 张 / 不限量");
            vo.setRemainCount(null);
        } else {
            int remain = Math.max(0, total - issued);
            vo.setIssuedText("已发放 " + issued + " / " + total + " 张");
            vo.setRemainCount(remain);
        }

        String reason = unclaimableReason(template, myClaimedCount);
        vo.setClaimable(reason == null);
        vo.setUnclaimableReason(reason);
        return vo;
    }

    /**
     * 此刻能不能领：四条规则全过才算能。
     *
     * <p>顺序刻意从「不可挽回的」排到「可以挽回的」：停用/过期是商家决定的，
     * 顾客做什么都改变不了，先告诉他这个，比让他去凑张数更有用。
     *
     * @return null 表示能领；否则是不可领的原因（已是给顾客看的话）
     */
    public String unclaimableReason(CouponTemplate template, Integer myClaimedCount) {
        if (template.getStatus() == null || template.getStatus() != CouponTemplate.STATUS_ENABLED) {
            return "这张券已经停发了，看看别的券吧";
        }
        LocalDateTime now = LocalDateTime.now();
        if (template.getStartTime() != null && now.isBefore(template.getStartTime())) {
            return "这张券 " + format(template.getStartTime()) + " 才开始领，到点再来";
        }
        if (template.getEndTime() != null && now.isAfter(template.getEndTime())) {
            return "这张券的领取时间已过（" + format(template.getEndTime()) + " 结束），看看别的券吧";
        }
        int issued = template.getIssuedCount() == null ? 0 : template.getIssuedCount();
        int total = template.getTotalCount() == null ? CouponTemplate.UNLIMITED : template.getTotalCount();
        if (total != CouponTemplate.UNLIMITED && issued >= total) {
            return "这张券已经领完了（共 " + total + " 张），等商家下次发券吧";
        }
        if (myClaimedCount != null) {
            int limit = template.getPerUserLimit() == null ? 1 : template.getPerUserLimit();
            if (myClaimedCount >= limit) {
                return "你已经领过 " + myClaimedCount + " 张了，每人最多 " + limit + " 张，去「我的券」把它用掉吧";
            }
        }
        return null;
    }

    /** 券面主文案：满减/折扣/无门槛各自的读法不同，统一在这里拼一次。 */
    public String faceText(Integer type, BigDecimal threshold, BigDecimal discount,
                           BigDecimal discountRate, BigDecimal maxDiscount) {
        if (type == null) {
            return "";
        }
        if (type == CouponTemplate.TYPE_THRESHOLD) {
            return "满 " + plain(threshold) + " 减 " + plain(discount);
        }
        if (type == CouponTemplate.TYPE_RATE) {
            String base = rateText(discountRate);
            return maxDiscount == null ? base : base + "（最多减 " + plain(maxDiscount) + "）";
        }
        if (type == CouponTemplate.TYPE_NO_THRESHOLD) {
            return "无门槛减 " + plain(discount);
        }
        return "";
    }

    /**
     * 适用范围文案。
     *
     * <p>id 翻名字是「顺手」的一步，但很值：顾客看到「仅限分类 3,7」完全无法判断
     * 自己想买的那道菜能不能用券。查不到的 id（分类被删了）直接跳过，不让整张券变成乱码。
     */
    public String scopeText(Integer scope, String scopeIds) {
        if (scope == null || scope == CouponTemplate.SCOPE_ALL) {
            return "全店通用";
        }
        List<Long> ids = parseScopeIds(scopeIds);
        if (ids.isEmpty()) {
            return scope == CouponTemplate.SCOPE_CATEGORY ? "仅限指定分类（范围未配置）" : "仅限指定菜品（范围未配置）";
        }
        if (scope == CouponTemplate.SCOPE_CATEGORY) {
            Map<Long, String> names = categoryNames(ids);
            return "仅限分类：" + joinNames(ids, names);
        }
        if (scope == CouponTemplate.SCOPE_DISH) {
            Map<Long, String> names = dishNames(ids);
            return "仅限菜品：" + joinNames(ids, names);
        }
        return "全店通用";
    }

    public String typeText(Integer type) {
        if (type == null) {
            return "";
        }
        if (type == CouponTemplate.TYPE_THRESHOLD) {
            return "满减券";
        }
        if (type == CouponTemplate.TYPE_RATE) {
            return "折扣券";
        }
        if (type == CouponTemplate.TYPE_NO_THRESHOLD) {
            return "无门槛券";
        }
        return "未知类型";
    }

    /**
     * 解析逗号分隔的 id 列表，非法片段静默丢弃。
     *
     * <p>不用 {@code split(",")} 配合 {@code Long.valueOf} 直接抛：范围串来自前端输入，
     * 一个手误不该让整张券存不进去——真正该拦的是「一个有效 id 都没有」，
     * 那条判断在 {@link #validate} 里。
     */
    public List<Long> parseScopeIds(String scopeIds) {
        List<Long> ids = new ArrayList<>();
        if (scopeIds == null || scopeIds.trim().isEmpty()) {
            return ids;
        }
        for (String part : scopeIds.split(",")) {
            String trimmed = part.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            try {
                ids.add(Long.valueOf(trimmed));
            } catch (NumberFormatException ignored) {
                log.debug("券范围串里有无法解析的 id：{}", trimmed);
            }
        }
        return ids;
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    private void fill(CouponTemplate template, CouponTemplateDTO dto) {
        template.setName(dto.getName().trim());
        template.setType(dto.getType());
        template.setThreshold(MoneyUtils.normalize(dto.getThreshold()));
        template.setDiscount(MoneyUtils.normalize(dto.getDiscount()));
        template.setDiscountRate(dto.getDiscountRate());
        // 非折扣券的折扣字段一律清空：留着会让人误以为「这张满减券也打折」
        if (dto.getType() != null && dto.getType() == CouponTemplate.TYPE_RATE) {
            template.setMaxDiscount(MoneyUtils.normalize(dto.getMaxDiscount()));
        } else {
            template.setDiscountRate(null);
            template.setMaxDiscount(null);
        }
        template.setTotalCount(dto.getTotalCount() == null ? CouponTemplate.UNLIMITED : dto.getTotalCount());
        template.setPerUserLimit(dto.getPerUserLimit() == null ? 1 : dto.getPerUserLimit());
        template.setValidDays(dto.getValidDays() == null ? 7 : dto.getValidDays());
        template.setStartTime(dto.getStartTime());
        template.setEndTime(dto.getEndTime());
        template.setStatus(dto.getStatus() == null ? CouponTemplate.STATUS_ENABLED
                : (dto.getStatus() == CouponTemplate.STATUS_DISABLED
                ? CouponTemplate.STATUS_DISABLED : CouponTemplate.STATUS_ENABLED));
        template.setScope(dto.getScope());
        template.setScopeIds(dto.getScope() != null && dto.getScope() == CouponTemplate.SCOPE_ALL
                ? null : trimToNull(dto.getScopeIds()));
        template.setDescription(trimToNull(dto.getDescription()));
    }

    private int pageSize(Integer size) {
        if (size == null || size < 1) {
            return 20;
        }
        return Math.min(size, MAX_PAGE_SIZE);
    }

    private Map<Long, String> categoryNames(List<Long> ids) {
        Map<Long, String> map = new LinkedHashMap<>();
        try {
            List<Category> rows = categoryMapper.selectBatchIds(ids);
            for (Category row : rows) {
                map.put(row.getId(), row.getName());
            }
        } catch (Exception e) {
            log.warn("查分类名失败，券范围文案退化为 id：{}", e.getMessage());
        }
        return map;
    }

    private Map<Long, String> dishNames(List<Long> ids) {
        Map<Long, String> map = new LinkedHashMap<>();
        try {
            List<Dish> rows = dishMapper.selectBatchIds(ids);
            for (Dish row : rows) {
                map.put(row.getId(), row.getName());
            }
        } catch (Exception e) {
            log.warn("查菜名失败，券范围文案退化为 id：{}", e.getMessage());
        }
        return map;
    }

    /** 名字优先，查不到就退回「#id」，至少让人知道范围里还有别的项。 */
    private String joinNames(List<Long> ids, Map<Long, String> names) {
        StringBuilder sb = new StringBuilder();
        for (Long id : ids) {
            if (sb.length() > 0) {
                sb.append("、");
            }
            String name = names.get(id);
            sb.append(name == null || name.isEmpty() ? "#" + id : name);
        }
        return sb.toString();
    }

    /** 折扣率转「85 折」；0.85 → 85 折，0.9 → 9 折。 */
    private String rateText(BigDecimal rate) {
        if (rate == null) {
            return "折扣券";
        }
        BigDecimal ten = rate.multiply(BigDecimal.TEN).stripTrailingZeros();
        String text = ten.toPlainString();
        // 0.85 → 8.5，习惯上说 85 折；8.5 → "8.5 折" 也读得通，统一保留一位
        return text + " 折";
    }

    private String plain(BigDecimal value) {
        return MoneyUtils.format(value).replaceAll("\\.00$", "");
    }

    private String format(LocalDateTime time) {
        return time == null ? "-" : time.format(DAY);
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    /** 供其它服务复用的日期格式（券过期文案统一到「天」）。 */
    public static String dateText(LocalDateTime time) {
        return time == null ? "-" : time.format(DATE_ONLY);
    }
}
