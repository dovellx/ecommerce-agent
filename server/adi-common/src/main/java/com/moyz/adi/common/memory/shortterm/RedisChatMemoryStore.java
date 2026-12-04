package com.moyz.adi.common.memory.shortterm;

import com.moyz.adi.common.config.AdiProperties;
import com.moyz.adi.common.cosntant.RedisKeyConstant;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.store.memory.chat.ChatMemoryStore;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.text.MessageFormat;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static dev.langchain4j.data.message.ChatMessageDeserializer.messagesFromJson;
import static dev.langchain4j.data.message.ChatMessageSerializer.messagesToJson;

/**
 * 基于 Redis 的短期会话记忆存储（替换原单机 MapDBChatMemoryStore）。
 * <ul>
 *     <li>Redis Key：{@code cs:memory:{memoryId}}，默认 TTL 24 小时；</li>
 *     <li>预留 {@link ChatMemoryReplayProvider} 扩展口：当 Redis 缺失时按序尝试从 DB 回放最近 N 轮并回填缓存；</li>
 *     <li>提供 {@link #appendMessage(Object, ChatMessage)} 便于 AI 回复与人工坐席回复写入同一上下文窗口。</li>
 * </ul>
 */
@Slf4j
@Component
public class RedisChatMemoryStore implements ChatMemoryStore {

    public static final Duration DEFAULT_TTL = Duration.ofHours(24);

    private final StringRedisTemplate stringRedisTemplate;
    private final List<ChatMemoryReplayProvider> replayProviders;
    private final Duration ttl;

    @Autowired
    public RedisChatMemoryStore(StringRedisTemplate stringRedisTemplate,
                                ObjectProvider<ChatMemoryReplayProvider> replayProviders,
                                AdiProperties adiProperties) {
        this(stringRedisTemplate,
                replayProviders.orderedStream().toList(),
                resolveTtl(adiProperties));
    }

    public RedisChatMemoryStore(StringRedisTemplate stringRedisTemplate,
                                List<ChatMemoryReplayProvider> replayProviders,
                                Duration ttl) {
        this.stringRedisTemplate = stringRedisTemplate;
        this.replayProviders = replayProviders != null ? List.copyOf(replayProviders) : List.of();
        this.ttl = (ttl != null && !ttl.isZero() && !ttl.isNegative()) ? ttl : DEFAULT_TTL;
    }

    @Override
    public List<ChatMessage> getMessages(Object memoryId) {
        String id = normalizeMemoryId(memoryId);
        if (id == null) {
            return new ArrayList<>();
        }
        String key = buildKey(id);
        String json = stringRedisTemplate.opsForValue().get(key);
        if (StringUtils.isNotBlank(json)) {
            try {
                List<ChatMessage> cached = messagesFromJson(json);
                return cached != null ? new ArrayList<>(cached) : new ArrayList<>();
            } catch (Exception e) {
                log.warn("Failed to deserialize chat memory from Redis, memoryId:{}, falling back to replay", id, e);
            }
        }

        List<ChatMessage> replayed = replayFromProviders(id);
        if (!replayed.isEmpty()) {
            List<ChatMessage> sanitized = sanitize(replayed);
            if (!sanitized.isEmpty()) {
                stringRedisTemplate.opsForValue().set(key, messagesToJson(sanitized), ttl);
                return new ArrayList<>(sanitized);
            }
        }
        return new ArrayList<>();
    }

    @Override
    public void updateMessages(Object memoryId, List<ChatMessage> messages) {
        String id = normalizeMemoryId(memoryId);
        if (id == null) {
            return;
        }
        String key = buildKey(id);
        if (messages == null || messages.isEmpty()) {
            stringRedisTemplate.delete(key);
            return;
        }
        List<ChatMessage> sanitized = sanitize(messages);
        if (sanitized.isEmpty()) {
            return;
        }
        stringRedisTemplate.opsForValue().set(key, messagesToJson(sanitized), ttl);
    }

    /**
     * 向指定会话短期记忆追加单条消息并刷新 TTL（适用于 AI 回复或人工坐席插话同步）。
     */
    public void appendMessage(Object memoryId, ChatMessage message) {
        if (message == null) {
            return;
        }
        String id = normalizeMemoryId(memoryId);
        if (id == null) {
            return;
        }
        List<ChatMessage> messages = new ArrayList<>(getMessages(id));
        messages.add(message);
        updateMessages(id, messages);
    }

    @Override
    public void deleteMessages(Object memoryId) {
        String id = normalizeMemoryId(memoryId);
        if (id == null) {
            return;
        }
        stringRedisTemplate.delete(buildKey(id));
    }

    public static String buildKey(String memoryId) {
        return MessageFormat.format(RedisKeyConstant.CS_MEMORY, memoryId);
    }

    private List<ChatMessage> replayFromProviders(String memoryId) {
        for (ChatMemoryReplayProvider provider : replayProviders) {
            try {
                List<ChatMessage> messages = provider.replay(memoryId);
                if (messages != null && !messages.isEmpty()) {
                    return messages;
                }
            } catch (Exception e) {
                log.warn("ChatMemoryReplayProvider {} failed for memoryId:{}",
                        provider.getClass().getSimpleName(), memoryId, e);
            }
        }
        return List.of();
    }

    /**
     * 清洗消息序列：去除队首孤立的 AiMessage，并确保 SystemMessage 仅保留在首位。
     */
    static List<ChatMessage> sanitize(List<ChatMessage> messages) {
        List<ChatMessage> copy = new ArrayList<>(messages);
        while (!copy.isEmpty() && copy.get(0) instanceof AiMessage) {
            copy.remove(0);
        }
        if (copy.isEmpty()) {
            return List.of();
        }
        List<ChatMessage> available = new ArrayList<>(copy.size());
        int startIndex = 0;
        if (copy.get(0) instanceof SystemMessage) {
            available.add(copy.get(0));
            startIndex = 1;
        }
        for (int i = startIndex; i < copy.size(); i++) {
            ChatMessage message = copy.get(i);
            if (!(message instanceof SystemMessage)) {
                available.add(message);
            }
        }
        return available;
    }

    private static String normalizeMemoryId(Object memoryId) {
        if (memoryId == null) {
            return null;
        }
        String str = String.valueOf(memoryId).trim();
        return str.isEmpty() ? null : str;
    }

    private static Duration resolveTtl(AdiProperties adiProperties) {
        if (adiProperties != null && adiProperties.getMemory() != null
                && adiProperties.getMemory().getShortTermTtlHours() > 0) {
            return Duration.ofHours(adiProperties.getMemory().getShortTermTtlHours());
        }
        return DEFAULT_TTL;
    }
}
