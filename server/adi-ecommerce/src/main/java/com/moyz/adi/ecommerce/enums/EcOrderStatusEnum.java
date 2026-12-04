package com.moyz.adi.ecommerce.enums;

import lombok.Getter;

import java.util.Arrays;

@Getter
public enum EcOrderStatusEnum {
    PENDING_PAY("PENDING_PAY"),
    PAID_UNSHIPPED("PAID_UNSHIPPED"),
    SHIPPED("SHIPPED"),
    DELIVERED("DELIVERED"),
    AFTER_SALE("AFTER_SALE"),
    COMPLETED("COMPLETED"),
    CANCELLED("CANCELLED");

    private final String value;

    EcOrderStatusEnum(String value) {
        this.value = value;
    }

    public static EcOrderStatusEnum fromValue(String value) {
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
