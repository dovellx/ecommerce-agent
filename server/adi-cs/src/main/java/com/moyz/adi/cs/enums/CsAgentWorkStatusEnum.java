package com.moyz.adi.cs.enums;

import lombok.Getter;

import java.util.Arrays;

@Getter
public enum CsAgentWorkStatusEnum {
    ONLINE("ONLINE"),
    BUSY("BUSY"),
    BREAK("BREAK"),
    OFFLINE("OFFLINE");

    private final String value;

    CsAgentWorkStatusEnum(String value) {
        this.value = value;
    }

    public static CsAgentWorkStatusEnum fromValue(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.trim().toUpperCase();
        return Arrays.stream(values()).filter(item -> item.value.equals(normalized)).findFirst().orElse(null);
    }
}
