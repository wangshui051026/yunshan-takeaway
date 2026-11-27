package com.yunshan.shop.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yunshan.common.exception.BusinessException;
import com.yunshan.common.result.ErrorCode;
import com.yunshan.shop.entity.DishFlavor;
import com.yunshan.shop.mapper.DishFlavorMapper;
import com.yunshan.user.vo.FlavorGroupVO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 菜品口味：读取分组、把用户选的口味校验并规范化。
 *
 * <p>入库格式统一为「微辣、不要葱」这种纯值串（{@code order_detail.flavor} 也是这个口径，
 * 厨房小票直接能读）。校验规则：
 * <ol>
 *   <li>每个值必须属于该菜品某个分组的可选值；</li>
 *   <li>同一分组最多选一个（不允许「微辣、重辣」）。</li>
 * </ol>
 *
 * <p>「必选组没选」不在服务端拦截，只把 {@code required} 下发给界面：
 * 口味是偏好不是交易规则，历史购物车行、外部调用都可能不带口味，
 * 在这里硬拦会把整条链路的可用性押在一个 UI 细节上。
 */
@Service
public class FlavorService {

    private static final Logger log = LoggerFactory.getLogger(FlavorService.class);

    /** 值之间的分隔符，与入库/展示保持一致 */
    public static final String SEPARATOR = "、";
    /** 兼容前端可能传的英文逗号 / 分号 */
    private static final String SPLIT_REGEX = "[、,，;；]";
    /** 忌口类分组允许不选 */
    private static final String OPTIONAL_KEYWORD = "忌口";

    private static final TypeReference<List<String>> STRING_LIST = new TypeReference<List<String>>() {
    };

    private final DishFlavorMapper dishFlavorMapper;
    private final ObjectMapper objectMapper;

    public FlavorService(DishFlavorMapper dishFlavorMapper, ObjectMapper objectMapper) {
        this.dishFlavorMapper = dishFlavorMapper;
        this.objectMapper = objectMapper;
    }

    /** 单个菜品的口味分组（无口味时返回空列表，不返回 null）。 */
    public List<FlavorGroupVO> groupsOf(Long dishId) {
        if (dishId == null) {
            return Collections.emptyList();
        }
        List<DishFlavor> rows = dishFlavorMapper.selectList(
                new LambdaQueryWrapper<DishFlavor>().eq(DishFlavor::getDishId, dishId).orderByAsc(DishFlavor::getId));
        List<FlavorGroupVO> groups = new ArrayList<>(rows.size());
        for (DishFlavor row : rows) {
            List<String> values = parseValues(row.getValue());
            if (values.isEmpty()) {
                continue;
            }
            groups.add(new FlavorGroupVO(row.getName(), values, !isOptional(row.getName())));
        }
        return groups;
    }

    /**
     * 校验并规范化用户选的口味。
     *
     * @param raw 形如「微辣、不要葱」，允许空
     * @return 规范化后的串；未选返回 null
     * @throws BusinessException 值不在可选范围内 / 同组多选
     */
    public String validate(Long dishId, String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return null;
        }
        List<FlavorGroupVO> groups = groupsOf(dishId);
        if (groups.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "该菜品不支持选择口味");
        }

        // 值 → 所属分组，便于判断"同组只能选一个"
        Map<String, FlavorGroupVO> ownerOf = new LinkedHashMap<>();
        for (FlavorGroupVO group : groups) {
            for (String value : group.getValues()) {
                ownerOf.putIfAbsent(value, group);
            }
        }

        Set<String> tokens = new LinkedHashSet<>();
        for (String part : raw.split(SPLIT_REGEX)) {
            String token = part == null ? "" : part.trim();
            if (!token.isEmpty()) {
                tokens.add(token);
            }
        }
        if (tokens.isEmpty()) {
            return null;
        }

        Map<String, String> chosenPerGroup = new LinkedHashMap<>();
        for (String token : tokens) {
            FlavorGroupVO group = ownerOf.get(token);
            if (group == null) {
                throw new BusinessException(ErrorCode.PARAM_ERROR,
                        "口味「" + token + "」不可选，请刷新页面后重试");
            }
            String previous = chosenPerGroup.putIfAbsent(group.getName(), token);
            if (previous != null) {
                throw new BusinessException(ErrorCode.PARAM_ERROR,
                        "「" + group.getName() + "」只能选一项，当前选了「" + previous + "」和「" + token + "」");
            }
        }

        return tokens.stream().collect(Collectors.joining(SEPARATOR));
    }

    /** 批量取多个菜品的口味分组（菜单一次查完，避免 N+1）。 */
    public Map<Long, List<FlavorGroupVO>> groupsOfDishes(List<Long> dishIds) {
        if (dishIds == null || dishIds.isEmpty()) {
            return Collections.emptyMap();
        }
        List<DishFlavor> rows = dishFlavorMapper.selectList(
                new LambdaQueryWrapper<DishFlavor>().in(DishFlavor::getDishId, dishIds).orderByAsc(DishFlavor::getId));
        Map<Long, List<FlavorGroupVO>> result = new LinkedHashMap<>();
        for (DishFlavor row : rows) {
            List<String> values = parseValues(row.getValue());
            if (values.isEmpty()) {
                continue;
            }
            result.computeIfAbsent(row.getDishId(), k -> new ArrayList<>())
                    .add(new FlavorGroupVO(row.getName(), values, !isOptional(row.getName())));
        }
        return result;
    }

    private boolean isOptional(String name) {
        return name != null && name.contains(OPTIONAL_KEYWORD);
    }

    private List<String> parseValues(String json) {
        if (json == null || json.trim().isEmpty()) {
            return Collections.emptyList();
        }
        try {
            List<String> values = objectMapper.readValue(json, STRING_LIST);
            return values == null ? Collections.<String>emptyList()
                    : values.stream()
                    .filter(v -> v != null && !v.trim().isEmpty())
                    .map(String::trim)
                    .collect(Collectors.toList());
        } catch (Exception e) {
            // 脏数据不该让整个菜单挂掉
            log.warn("口味值解析失败，已跳过。raw={}", json);
            return Collections.emptyList();
        }
    }

    /** 哪些菜需要选规格：菜单一次查完，只有 dish_id 一列。 */
    public Set<Long> dishIdsWithFlavor(List<Long> dishIds) {
        if (dishIds == null || dishIds.isEmpty()) {
            return Collections.emptySet();
        }
        List<DishFlavor> rows = dishFlavorMapper.selectList(
                new LambdaQueryWrapper<DishFlavor>()
                        .select(DishFlavor::getDishId)
                        .in(DishFlavor::getDishId, dishIds));
        return rows.stream().map(DishFlavor::getDishId).collect(Collectors.toSet());
    }

    /** 便于测试断言：返回某菜品所有可选值的去重集合。 */
    public Set<String> allowedValues(Long dishId) {
        Set<String> all = new HashSet<>();
        for (FlavorGroupVO group : groupsOf(dishId)) {
            all.addAll(group.getValues());
        }
        return all;
    }
}
