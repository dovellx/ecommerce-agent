package com.moyz.adi.cs.action;

import lombok.Getter;
import org.apache.commons.lang3.StringUtils;

/**
 * 电商写操作二次确认动作类型枚举。
 */
@Getter
public enum CsActionTypeEnum {

    CREATE_AFTER_SALE("CREATE_AFTER_SALE", "提交售后申请"),
    CANCEL_ORDER("CANCEL_ORDER", "取消订单"),
    UPDATE_ADDRESS("UPDATE_ADDRESS", "修改收货地址");

    private final String value;
    private final String label;

    CsActionTypeEnum(String value, String label) {
        this.value = value;
        this.label = label;
    }

    public static CsActionTypeEnum fromValue(String raw) {
        if (StringUtils.isBlank(raw)) {
            return null;
        }
        String normalized = raw.trim().toUpperCase();
        for (CsActionTypeEnum item : values()) {
            if (item.value.equals(normalized)) {
                return item;
            }
        }
        return null;
    }
}
