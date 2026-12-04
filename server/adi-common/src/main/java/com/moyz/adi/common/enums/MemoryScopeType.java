package com.moyz.adi.common.enums;

import lombok.Getter;
import org.apache.commons.lang3.StringUtils;

/**
 * 长期记忆作用域类型：将原绑定 characterId 的三通道记忆解耦，支持：
 * <ul>
 *   <li>{@link #CHARACTER}：兼容旧角色对话记忆</li>
 *   <li>{@link #CUSTOMER}：电商智能客服「买家画像记忆」（语义事实 + 情景事件，按 customerId 隔离）</li>
 *   <li>{@link #BOT}：电商智能客服「客服口径指令」（行为规则，按 botId 隔离）</li>
 * </ul>
 */
@Getter
public enum MemoryScopeType {

    CHARACTER("CHARACTER"),
    CUSTOMER("CUSTOMER"),
    BOT("BOT");

    private final String value;

    MemoryScopeType(String value) {
        this.value = value;
    }

    public static MemoryScopeType fromValue(String raw) {
        if (StringUtils.isBlank(raw)) {
            return CHARACTER;
        }
        String normalized = raw.trim().toUpperCase();
        for (MemoryScopeType type : values()) {
            if (type.value.equals(normalized)) {
                return type;
            }
        }
        return CHARACTER;
    }
}
