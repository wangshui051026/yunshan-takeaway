package com.yunshan.stock.vo;

import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 沽清操作记录。
 *
 * <p>{@code actionText} 是后端给的展示文案，不让前端写「1 → 沽清 / 2 → 恢复」的映射表：
 * 那种映射一旦加到第三个动作（比如「自动沽清」）就得三个前端各改一遍，
 * 而这本来就是后端的领域知识。
 *
 * <p>{@code dishName} / {@code operatorName} 可能为 null：
 * 菜品被逻辑删除、员工离职后姓名查不到，但记录本身仍要能看到。
 * 前端对 null 显示成「已删除菜品」/「系统」即可。
 */
@Data
public class SoldoutRecordVO {

    private Long id;
    private Long dishId;
    private String dishName;

    private LocalDate stockDate;

    /** 1 沽清 / 2 恢复。 */
    private Integer action;

    /** 「沽清」/「恢复售卖」，直接展示。 */
    private String actionText;

    private Long operatorId;
    private String operatorName;

    private String reason;

    private LocalDateTime createTime;
}
