package com.moyz.adi.common.enums;

import lombok.Getter;
import org.apache.commons.lang3.StringUtils;

/**
 * 知识库业务分类标签：用于按客服意图过滤检索范围。
 */
@Getter
public enum KbBizCategoryEnum {

    PRODUCT("PRODUCT", "商品知识"),
    POLICY("POLICY", "售后与服务政策"),
    PROMOTION("PROMOTION", "活动与优惠"),
    FAQ("FAQ", "高频问答");

    private final String value;
    private final String label;

    KbBizCategoryEnum(String value, String label) {
        this.value = value;
        this.label = label;
    }

    public static KbBizCategoryEnum fromValue(String raw) {
        if (StringUtils.isBlank(raw)) {
            return null;
        }
        String normalized = raw.trim().toUpperCase();
        for (KbBizCategoryEnum item : values()) {
            if (item.value.equals(normalized)) {
                return item;
            }
        }
        return null;
    }

    public static KbBizCategoryEnum fromValueOrDefault(String raw, KbBizCategoryEnum fallback) {
        KbBizCategoryEnum parsed = fromValue(raw);
        return parsed != null ? parsed : fallback;
    }
}
