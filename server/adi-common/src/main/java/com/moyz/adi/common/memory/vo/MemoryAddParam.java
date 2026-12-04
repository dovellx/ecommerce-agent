package com.moyz.adi.common.memory.vo;

import com.moyz.adi.common.entity.User;
import lombok.Builder;
import lombok.Getter;

/**
 * Parameters for long-term memory add operation.
 * <p>
 * 支持解耦后的按作用域分发：
 * <ul>
 *   <li>传统角色模式：传 {@code characterId}，三通道自动归属 {@code CHARACTER:characterId}</li>
 *   <li>电商客服模式：传 {@code semanticScope/episodicScope = CUSTOMER:customerId}、{@code instructionScope = BOT:botId}，彻底脱离 {@code characterId}</li>
 * </ul>
 * </p>
 */
@Getter
@Builder
public class MemoryAddParam {

    /**
     * Character ID to associate memory with (legacy character chat mode; optional when scopes are provided).
     */
    private final Long characterId;

    /**
     * 语义记忆作用域（如买家画像 MemoryScope.ofCustomer(customerId)）。未传时回退至 CHARACTER:characterId。
     */
    private final MemoryScope semanticScope;

    /**
     * 情景记忆作用域（如买家近期事件 MemoryScope.ofCustomer(customerId)）。未传时回退至 CHARACTER:characterId。
     */
    private final MemoryScope episodicScope;

    /**
     * 指令记忆作用域（如客服口径指令 MemoryScope.ofBot(botId)）。未传时回退至 CHARACTER:characterId。
     */
    private final MemoryScope instructionScope;

    /**
     * 是否跳过指令记忆提取（如买家普通对话仅提炼买家画像，防止买家话术污染机器人全局口径）。
     */
    private final boolean skipInstructionExtraction;

    /**
     * LLM model platform name.
     */
    private final String modelPlatform;

    /**
     * LLM model name.
     */
    private final String modelName;

    /**
     * User's original message.
     */
    private final String userMessage;

    /**
     * Assistant's reply message.
     */
    private final String assistantMessage;

    /**
     * Current user (passed explicitly to avoid ThreadLocal issues in async context; nullable for C-end visitors).
     */
    private final User user;

    /**
     * Whether the LLM model is free for the user.
     */
    private final boolean isFreeToken;

    /**
     * Source message ID this memory is derived from.
     */
    private final Long sourceMsgId;

    public MemoryScope resolveSemanticScope() {
        if (semanticScope != null) {
            return semanticScope;
        }
        return characterId != null ? MemoryScope.ofCharacter(characterId) : null;
    }

    public MemoryScope resolveEpisodicScope() {
        if (episodicScope != null) {
            return episodicScope;
        }
        return characterId != null ? MemoryScope.ofCharacter(characterId) : null;
    }

    public MemoryScope resolveInstructionScope() {
        if (instructionScope != null) {
            return instructionScope;
        }
        return characterId != null ? MemoryScope.ofCharacter(characterId) : null;
    }

    public Long resolveOwnerUserId() {
        return user != null && user.getId() != null ? user.getId() : -1L;
    }
}
