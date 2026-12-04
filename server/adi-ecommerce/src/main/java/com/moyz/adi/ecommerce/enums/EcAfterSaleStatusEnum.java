package com.moyz.adi.ecommerce.enums;

import lombok.Getter;

import java.util.Arrays;

@Getter
public enum EcAfterSaleStatusEnum {
    PENDING_REVIEW("PENDING_REVIEW"),
    APPROVED("APPROVED"),
    RETURNING("RETURNING"),
    REFUNDED("REFUNDED"),
    REJECTED("REJECTED");

    private final String value;

    EcAfterSaleStatusEnum(String value) {
        this.value = value;
    }

    public static EcAfterSaleStatusEnum fromValue(String value) {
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
