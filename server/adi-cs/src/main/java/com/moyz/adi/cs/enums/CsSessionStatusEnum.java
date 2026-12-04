package com.moyz.adi.cs.enums;

import lombok.Getter;

import java.util.Arrays;

@Getter
public enum CsSessionStatusEnum {
    AI_SERVING("AI_SERVING"),
    QUEUING("QUEUING"),
    AGENT_SERVING("AGENT_SERVING"),
    CLOSED("CLOSED");

    private final String value;

    CsSessionStatusEnum(String value) {
        this.value = value;
    }

    public static CsSessionStatusEnum fromValue(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.trim().toUpperCase();
        return Arrays.stream(values()).filter(item -> item.value.equals(normalized)).findFirst().orElse(null);
    }
}
