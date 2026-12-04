package com.moyz.adi.cs.enums;

import lombok.Getter;

import java.util.Arrays;

@Getter
public enum CsQuickReplyScopeEnum {
    GLOBAL("GLOBAL"),
    PERSONAL("PERSONAL");

    private final String value;

    CsQuickReplyScopeEnum(String value) {
        this.value = value;
    }

    public static CsQuickReplyScopeEnum fromValue(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.trim().toUpperCase();
        return Arrays.stream(values()).filter(item -> item.value.equals(normalized)).findFirst().orElse(null);
    }
}
