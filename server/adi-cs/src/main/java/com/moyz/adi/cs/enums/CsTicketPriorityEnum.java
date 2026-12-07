package com.moyz.adi.cs.enums;

import lombok.Getter;

@Getter
public enum CsTicketPriorityEnum {

    P1("P1", "紧急 (2h SLA)", 2),
    P2("P2", "高优 (8h SLA)", 8),
    P3("P3", "普通 (24h SLA)", 24),
    P4("P4", "低优 (48h SLA)", 48);

    private final String value;
    private final String label;
    private final int slaHours;

    CsTicketPriorityEnum(String value, String label, int slaHours) {
        this.value = value;
        this.label = label;
        this.slaHours = slaHours;
    }

    public static CsTicketPriorityEnum fromValueOrDefault(String raw, CsTicketPriorityEnum fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        for (CsTicketPriorityEnum item : values()) {
            if (item.value.equalsIgnoreCase(raw.trim())) {
                return item;
            }
        }
        return fallback;
    }
}
