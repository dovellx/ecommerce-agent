package com.moyz.adi.ecommerce.enums;

import lombok.Getter;

import java.util.Arrays;

@Getter
public enum EcProductStatusEnum {
    ON_SALE("ON_SALE"),
    OFF_SHELF("OFF_SHELF"),
    OUT_OF_STOCK("OUT_OF_STOCK");

    private final String value;

    EcProductStatusEnum(String value) {
        this.value = value;
    }

    public static EcProductStatusEnum fromValue(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.trim().toUpperCase();
        return Arrays.stream(values())
                .filter(item -> item.value.equals(normalized))
                .findFirst()
                .orElse(null);
    }
}
