package com.moyz.adi.ecommerce.enums;

import lombok.Getter;

import java.util.Arrays;

@Getter
public enum EcAfterSaleTypeEnum {
    REFUND_ONLY("REFUND_ONLY"),
    RETURN_REFUND("RETURN_REFUND"),
    EXCHANGE("EXCHANGE");

    private final String value;

    EcAfterSaleTypeEnum(String value) {
        this.value = value;
    }

    public static EcAfterSaleTypeEnum fromValue(String value) {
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
