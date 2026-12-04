package com.moyz.adi.cs.enums;

import lombok.Getter;

import java.util.Arrays;

@Getter
public enum CsCustomerChannelEnum {
    WEB("WEB"),
    WIDGET("WIDGET");

    private final String value;

    CsCustomerChannelEnum(String value) {
        this.value = value;
    }

    public static CsCustomerChannelEnum fromValue(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.trim().toUpperCase();
        return Arrays.stream(values()).filter(item -> item.value.equals(normalized)).findFirst().orElse(null);
    }
}
