package com.moyz.adi.cs.enums;

import lombok.Getter;

import java.util.Arrays;

@Getter
public enum CsMessageFeedbackEnum {
    NONE("NONE"),
    LIKE("LIKE"),
    DISLIKE("DISLIKE");

    private final String value;

    CsMessageFeedbackEnum(String value) {
        this.value = value;
    }

    public static CsMessageFeedbackEnum fromValue(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.trim().toUpperCase();
        return Arrays.stream(values()).filter(item -> item.value.equals(normalized)).findFirst().orElse(null);
    }
}
