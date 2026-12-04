package com.moyz.adi.common.memory.shortterm;

import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.UserMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;
import java.util.List;

import static dev.langchain4j.data.message.ChatMessageDeserializer.messagesFromJson;
import static dev.langchain4j.data.message.ChatMessageSerializer.messagesToJson;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RedisChatMemoryStoreTest {

    private static final String SESSION_UUID = "0195a0b1c2d37e4f8a9b0c1d2e3f4a5b";
    private static final String EXPECTED_KEY = "cs:memory:" + SESSION_UUID;
    private static final Duration TTL = Duration.ofHours(24);

    private StringRedisTemplate redisTemplate;
    private ValueOperations<String, String> valueOps;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        redisTemplate = mock(StringRedisTemplate.class);
        valueOps = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
    }

    @Test
    void updateMessagesSanitizesAndWritesWithTtl() {
        RedisChatMemoryStore store = new RedisChatMemoryStore(redisTemplate, List.of(), TTL);
        List<ChatMessage> input = List.of(
                AiMessage.from("stray-leading-ai"),
                SystemMessage.from("system-1"),
                UserMessage.from("hello"),
                SystemMessage.from("system-duplicate"),
                AiMessage.builder().text("hi there").thinking("reasoning").build()
        );

        store.updateMessages(SESSION_UUID, input);

        ArgumentCaptor<String> jsonCaptor = ArgumentCaptor.forClass(String.class);
        verify(valueOps).set(eq(EXPECTED_KEY), jsonCaptor.capture(), eq(TTL));
        List<ChatMessage> persisted = messagesFromJson(jsonCaptor.getValue());
        assertEquals(3, persisted.size());
        assertInstanceOf(SystemMessage.class, persisted.get(0));
        assertInstanceOf(UserMessage.class, persisted.get(1));
        AiMessage ai = assertInstanceOf(AiMessage.class, persisted.get(2));
        assertEquals("hi there", ai.text());
        assertEquals("reasoning", ai.thinking());
    }

    @Test
    void getMessagesReturnsCachedValueWithoutCallingReplay() {
        ChatMemoryReplayProvider provider = mock(ChatMemoryReplayProvider.class);
        RedisChatMemoryStore store = new RedisChatMemoryStore(redisTemplate, List.of(provider), TTL);
        List<ChatMessage> cached = List.of(UserMessage.from("order status?"), AiMessage.from("shipped"));
        when(valueOps.get(EXPECTED_KEY)).thenReturn(messagesToJson(cached));

        List<ChatMessage> result = store.getMessages(SESSION_UUID);

        assertEquals(2, result.size());
        verify(provider, never()).replay(anyString());
    }

    @Test
    void getMessagesFallsBackToReplayProviderAndBackfillsRedis() {
        ChatMemoryReplayProvider emptyProvider = id -> List.of();
        ChatMemoryReplayProvider dbProvider = id -> List.of(
                UserMessage.from("where is my parcel?"),
                AiMessage.from("In transit via SF Express")
        );
        RedisChatMemoryStore store = new RedisChatMemoryStore(redisTemplate, List.of(emptyProvider, dbProvider), TTL);
        when(valueOps.get(EXPECTED_KEY)).thenReturn(null);

        List<ChatMessage> result = store.getMessages(SESSION_UUID);

        assertEquals(2, result.size());
        assertInstanceOf(UserMessage.class, result.get(0));
        assertInstanceOf(AiMessage.class, result.get(1));
        verify(valueOps).set(eq(EXPECTED_KEY), anyString(), eq(TTL));
    }

    @Test
    void getMessagesReturnsEmptyWhenMissAndNoProviders() {
        RedisChatMemoryStore store = new RedisChatMemoryStore(redisTemplate, List.of(), TTL);
        when(valueOps.get(EXPECTED_KEY)).thenReturn(null);

        List<ChatMessage> result = store.getMessages(SESSION_UUID);

        assertTrue(result.isEmpty());
        verify(valueOps, never()).set(anyString(), anyString(), any(Duration.class));
    }

    @Test
    void appendMessageReadsAppendsAndWritesBack() {
        RedisChatMemoryStore store = new RedisChatMemoryStore(redisTemplate, List.of(), TTL);
        List<ChatMessage> existing = List.of(UserMessage.from("need refund"));
        when(valueOps.get(EXPECTED_KEY)).thenReturn(messagesToJson(existing));

        store.appendMessage(SESSION_UUID, AiMessage.from("Sure, please confirm the order."));

        ArgumentCaptor<String> jsonCaptor = ArgumentCaptor.forClass(String.class);
        verify(valueOps).set(eq(EXPECTED_KEY), jsonCaptor.capture(), eq(TTL));
        List<ChatMessage> persisted = messagesFromJson(jsonCaptor.getValue());
        assertEquals(2, persisted.size());
        assertEquals("Sure, please confirm the order.", ((AiMessage) persisted.get(1)).text());
    }

    @Test
    void deleteMessagesRemovesRedisKey() {
        RedisChatMemoryStore store = new RedisChatMemoryStore(redisTemplate, List.of(), TTL);

        store.deleteMessages(SESSION_UUID);

        verify(redisTemplate).delete(EXPECTED_KEY);
    }

    @Test
    void updateMessagesWithEmptyListDeletesKey() {
        RedisChatMemoryStore store = new RedisChatMemoryStore(redisTemplate, List.of(), TTL);

        store.updateMessages(SESSION_UUID, List.of());

        verify(redisTemplate).delete(EXPECTED_KEY);
        verify(valueOps, never()).set(anyString(), anyString(), any(Duration.class));
    }
}
