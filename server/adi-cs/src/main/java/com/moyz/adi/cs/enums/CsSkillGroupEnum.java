package com.moyz.adi.cs.enums;

import lombok.Getter;

import java.util.Arrays;

@Getter
public enum CsSkillGroupEnum {
    GENERAL("GENERAL"),
    PRE_SALE("PRE_SALE"),
    AFTER_SALE("AFTER_SALE"),
    VIP("VIP");

    private final String value;

    CsSkillGroupEnum(String value) {
        this.value = value;
    }

    public static CsSkillGroupEnum fromValue(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.trim().toUpperCase();
        return Arrays.stream(values()).filter(item -> item.value.equals(normalized)).findFirst().orElse(null);
    }
}
