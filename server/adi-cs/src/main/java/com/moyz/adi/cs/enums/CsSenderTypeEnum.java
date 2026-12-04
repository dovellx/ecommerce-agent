package com.moyz.adi.cs.enums;

import lombok.Getter;

import java.util.Arrays;

@Getter
public enum CsSenderTypeEnum {
    CUSTOMER("CUSTOMER"),
    AI("AI"),
    AGENT("AGENT"),
    SYSTEM("SYSTEM");

    private final String value;

    CsSenderTypeEnum(String value) {
        this.value = value;
    }

    public static CsSenderTypeEnum fromValue(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.trim().toUpperCase();
        return Arrays.stream(values()).filter(item -> item.value.equals(normalized)).findFirst().orElse(null);
    }
}
