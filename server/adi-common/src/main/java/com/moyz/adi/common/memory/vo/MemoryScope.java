package com.moyz.adi.common.memory.vo;

import com.moyz.adi.common.enums.MemoryScopeType;
import lombok.EqualsAndHashCode;
import lombok.Getter;

import java.util.Objects;

/**
 * 长期记忆归属作用域值对象，解耦对 {@code characterId} 的硬绑定。
 */
@Getter
@EqualsAndHashCode
public final class MemoryScope {

    private final MemoryScopeType scopeType;
    private final Long scopeId;

    private MemoryScope(MemoryScopeType scopeType, Long scopeId) {
        this.scopeType = Objects.requireNonNull(scopeType, "scopeType must not be null");
        this.scopeId = Objects.requireNonNull(scopeId, "scopeId must not be null");
    }

    public static MemoryScope of(MemoryScopeType scopeType, Long scopeId) {
        return new MemoryScope(scopeType, scopeId);
    }

    public static MemoryScope ofCharacter(Long characterId) {
        return new MemoryScope(MemoryScopeType.CHARACTER, characterId);
    }

    public static MemoryScope ofCustomer(Long customerId) {
        return new MemoryScope(MemoryScopeType.CUSTOMER, customerId);
    }

    public static MemoryScope ofBot(Long botId) {
        return new MemoryScope(MemoryScopeType.BOT, botId);
    }

    public boolean isCharacter() {
        return scopeType == MemoryScopeType.CHARACTER;
    }

    /**
     * 兼容旧列 character_id：仅 CHARACTER 作用域回填实际 characterId，CUSTOMER/BOT 填 0L 避免与旧角色主键碰撞。
     */
    public Long legacyCharacterId() {
        return isCharacter() ? scopeId : 0L;
    }

    public String cacheKey() {
        return scopeType.getValue() + ":" + scopeId;
    }

    @Override
    public String toString() {
        return cacheKey();
    }
}
