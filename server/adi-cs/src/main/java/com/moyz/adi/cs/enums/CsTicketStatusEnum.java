package com.moyz.adi.cs.enums;

import lombok.Getter;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * 客服工单生命周期状态机：
 * OPEN -> ASSIGNED -> IN_PROGRESS -> PENDING_CUSTOMER -> RESOLVED -> CLOSED
 */
@Getter
public enum CsTicketStatusEnum {

    OPEN("OPEN", "待分配"),
    ASSIGNED("ASSIGNED", "已分配"),
    IN_PROGRESS("IN_PROGRESS", "处理中"),
    PENDING_CUSTOMER("PENDING_CUSTOMER", "待买家反馈"),
    RESOLVED("RESOLVED", "已解决"),
    CLOSED("CLOSED", "已关闭");

    private static final Map<CsTicketStatusEnum, Set<CsTicketStatusEnum>> ALLOWED_TRANSITIONS = Map.of(
            OPEN, EnumSet.of(ASSIGNED, IN_PROGRESS, RESOLVED, CLOSED),
            ASSIGNED, EnumSet.of(IN_PROGRESS, PENDING_CUSTOMER, RESOLVED, CLOSED),
            IN_PROGRESS, EnumSet.of(ASSIGNED, PENDING_CUSTOMER, RESOLVED, CLOSED),
            PENDING_CUSTOMER, EnumSet.of(IN_PROGRESS, RESOLVED, CLOSED),
            RESOLVED, EnumSet.of(CLOSED, IN_PROGRESS),
            CLOSED, EnumSet.noneOf(CsTicketStatusEnum.class)
    );

    private final String value;
    private final String label;

    CsTicketStatusEnum(String value, String label) {
        this.value = value;
        this.label = label;
    }

    public boolean canTransitionTo(CsTicketStatusEnum target) {
        if (target == null || target == this) {
            return false;
        }
        return ALLOWED_TRANSITIONS.getOrDefault(this, EnumSet.noneOf(CsTicketStatusEnum.class)).contains(target);
    }

    public boolean isTerminal() {
        return this == CLOSED;
    }

    public boolean isActiveForSla() {
        return this == OPEN || this == ASSIGNED || this == IN_PROGRESS || this == PENDING_CUSTOMER;
    }

    public static CsTicketStatusEnum fromValue(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        for (CsTicketStatusEnum item : values()) {
            if (item.value.equalsIgnoreCase(raw.trim())) {
                return item;
            }
        }
        return null;
    }
}
