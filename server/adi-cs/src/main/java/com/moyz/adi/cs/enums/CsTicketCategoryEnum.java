package com.moyz.adi.cs.enums;

import lombok.Getter;

@Getter
public enum CsTicketCategoryEnum {

    REFUND("REFUND", "退款售后"),
    EXCHANGE("EXCHANGE", "换货/补发"),
    LOGISTICS("LOGISTICS", "物流催件/丢件"),
    COMPLAINT("COMPLAINT", "服务投诉"),
    INVOICE("INVOICE", "发票税务"),
    OTHER("OTHER", "其他咨询");

    private final String value;
    private final String label;

    CsTicketCategoryEnum(String value, String label) {
        this.value = value;
        this.label = label;
    }

    public static CsTicketCategoryEnum fromValueOrDefault(String raw, CsTicketCategoryEnum fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        for (CsTicketCategoryEnum item : values()) {
            if (item.value.equalsIgnoreCase(raw.trim())) {
                return item;
            }
        }
        return fallback;
    }
}
