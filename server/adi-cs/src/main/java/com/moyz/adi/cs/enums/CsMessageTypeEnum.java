package com.moyz.adi.cs.enums;

import lombok.Getter;

import java.util.Arrays;

@Getter
public enum CsMessageTypeEnum {
    TEXT("TEXT"),
    IMAGE("IMAGE"),
    AUDIO("AUDIO"),
    CARD_PRODUCT("CARD_PRODUCT"),
    CARD_ORDER("CARD_ORDER"),
    CARD_LOGISTICS("CARD_LOGISTICS"),
    CARD_ACTION_CONFIRM("CARD_ACTION_CONFIRM"),
    CARD_CSAT("CARD_CSAT"),
    SYSTEM_EVENT("SYSTEM_EVENT");

    private final String value;

    CsMessageTypeEnum(String value) {
        this.value = value;
    }

    public static CsMessageTypeEnum fromValue(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.trim().toUpperCase();
        return Arrays.stream(values()).filter(item -> item.value.equals(normalized)).findFirst().orElse(null);
    }
}
