package com.moyz.adi.common.memory.shortterm;

import dev.langchain4j.data.message.ChatMessage;

import java.util.List;

/**
 * 短期记忆 Redis 未命中时的数据库回放扩展口（SPI）。
 * <p>
 * 后续阶段（如 Phase 1/2 从 {@code cs_message} 或历史消息表加载最近 N 轮对话）实现此接口并注册为
 * Spring Bean 后，{@link RedisChatMemoryStore} 在缓存未命中时自动按序调用并回填 Redis。
 * </p>
 */
@FunctionalInterface
public interface ChatMemoryReplayProvider {

    /**
     * 按记忆标识（通常为 {@code sessionUuid} 或 {@code characterUuid}）从数据库回放历史消息。
     *
     * @param memoryId 会话记忆标识（UUID）
     * @return 按时间升序排列的历史消息；无对应记录时返回空列表
     */
    List<ChatMessage> replay(String memoryId);
}
