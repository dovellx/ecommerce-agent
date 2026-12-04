package com.moyz.adi.ecommerce.enums;

import lombok.Getter;

import java.util.Arrays;

@Getter
public enum EcLogisticsStatusEnum {
    IN_TRANSIT("IN_TRANSIT"),
    OUT_FOR_DELIVERY("OUT_FOR_DELIVERY"),
    DELIVERED("DELIVERED"),
    EXCEPTION("EXCEPTION");

    private final String value;

    EcLogisticsStatusEnum(String value) {
        this.value = value;
    }

    public static EcLogisticsStatusEnum fromValue(String value) {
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
