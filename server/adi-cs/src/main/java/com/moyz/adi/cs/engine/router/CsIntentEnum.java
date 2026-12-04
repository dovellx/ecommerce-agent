package com.moyz.adi.cs.engine.router;

import lombok.Getter;
import org.apache.commons.lang3.StringUtils;

/**
 * L3 电商客服意图分类枚举（四大核心电商场景 + 通用闲聊兜底）。
 */
@Getter
public enum CsIntentEnum {

    PRE_SALE("PRE_SALE", "售前导购"),
    IN_SALE("IN_SALE", "售中查单物流"),
    AFTER_SALE("AFTER_SALE", "售后维权"),
    POLICY_FAQ("POLICY_FAQ", "规则政策问答"),
    CHITCHAT_OTHER("CHITCHAT_OTHER", "通用咨询");

    private final String value;
    private final String label;

    CsIntentEnum(String value, String label) {
        this.value = value;
        this.label = label;
    }

    public static CsIntentEnum fromValue(String raw) {
        if (StringUtils.isBlank(raw)) {
            return null;
        }
        String normalized = raw.trim().toUpperCase();
        for (CsIntentEnum item : values()) {
            if (item.value.equals(normalized)) {
                return item;
            }
        }
        return null;
    }
}
