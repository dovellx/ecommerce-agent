package com.moyz.adi.cs.enums;

import lombok.Getter;

import java.util.Arrays;

@Getter
public enum CsVipLevelEnum {
    NORMAL("NORMAL"),
    SILVER("SILVER"),
    GOLD("GOLD"),
    VIP("VIP");

    private final String value;

    CsVipLevelEnum(String value) {
        this.value = value;
    }

    public static CsVipLevelEnum fromValue(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.trim().toUpperCase();
        return Arrays.stream(values()).filter(item -> item.value.equals(normalized)).findFirst().orElse(null);
    }
}
