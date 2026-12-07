package com.moyz.adi.cs.enums;

import lombok.Getter;

@Getter
public enum CsTicketSourceEnum {

    CUSTOMER_OFFLINE("CUSTOMER_OFFLINE", "买家离线/排队留言"),
    AI_ESCALATION("AI_ESCALATION", "AI复杂售后升级"),
    AGENT_TRANSFER("AGENT_TRANSFER", "坐席一键转单");

    private final String value;
    private final String label;

    CsTicketSourceEnum(String value, String label) {
        this.value = value;
        this.label = label;
    }

    public static CsTicketSourceEnum fromValueOrDefault(String raw, CsTicketSourceEnum fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        for (CsTicketSourceEnum item : values()) {
            if (item.value.equalsIgnoreCase(raw.trim())) {
                return item;
            }
        }
        return fallback;
    }
}
