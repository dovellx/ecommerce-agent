package com.moyz.adi.cs.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.moyz.adi.common.exception.BaseException;
import com.moyz.adi.common.memory.shortterm.RedisChatMemoryStore;
import com.moyz.adi.common.util.JsonUtil;
import com.moyz.adi.cs.auth.CsVisitorContext;
import com.moyz.adi.cs.auth.CsVisitorPrincipal;
import com.moyz.adi.cs.dto.CsBindBuyerReq;
import com.moyz.adi.cs.dto.CsBotPublicResp;
import com.moyz.adi.cs.dto.CsDemoBuyerResp;
import com.moyz.adi.cs.dto.CsMessageResp;
import com.moyz.adi.cs.dto.CsMessageSendReq;
import com.moyz.adi.cs.dto.CsSessionResp;
import com.moyz.adi.cs.dto.CsVisitorAuthReq;
import com.moyz.adi.cs.dto.CsVisitorResp;
import com.moyz.adi.cs.entity.CsCustomer;
import com.moyz.adi.cs.entity.CsMessage;
import com.moyz.adi.cs.entity.CsSession;
import com.moyz.adi.cs.enums.CsSenderTypeEnum;
import com.moyz.adi.cs.enums.CsSessionStatusEnum;
import com.moyz.adi.cs.mapper.CsMessageMapper;
import com.moyz.adi.cs.mapper.CsSessionMapper;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.UserMessage;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;

import java.lang.reflect.Field;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CsVisitorAndSessionServiceTest {

    private CsCustomerService csCustomerService;
    private StringRedisTemplate redisTemplate;
    private ValueOperations<String, String> valueOps;
    private CsVisitorAuthService visitorAuthService;

    private CsSessionMapper csSessionMapper;
    private CsMessageMapper csMessageMapper;
    private RedisChatMemoryStore memoryStore;
    private CsMessageService csMessageService;
    private CsChatMemoryReplayProvider replayProvider;

    @BeforeAll
    static void initTableInfo() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "cs-fixture");
        TableInfoHelper.initTableInfo(assistant, CsCustomer.class);
        TableInfoHelper.initTableInfo(assistant, CsSession.class);
        TableInfoHelper.initTableInfo(assistant, CsMessage.class);
    }

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setup() {
        csCustomerService = mock(CsCustomerService.class);
        redisTemplate = mock(StringRedisTemplate.class);
        valueOps = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);

        visitorAuthService = new CsVisitorAuthService();
        ReflectionTestUtils.setField(visitorAuthService, "csCustomerService", csCustomerService);
        ReflectionTestUtils.setField(visitorAuthService, "stringRedisTemplate", redisTemplate);

        csSessionMapper = mock(CsSessionMapper.class);
        csMessageMapper = mock(CsMessageMapper.class);
        memoryStore = mock(RedisChatMemoryStore.class);

        csMessageService = new CsMessageService();
        ReflectionTestUtils.setField(csMessageService, "baseMapper", csMessageMapper);
        ReflectionTestUtils.setField(csMessageService, "entityClass", CsMessage.class);
        ReflectionTestUtils.setField(csMessageService, "mapperClass", CsMessageMapper.class);
        ReflectionTestUtils.setField(csMessageService, "csSessionMapper", csSessionMapper);
        ReflectionTestUtils.setField(csMessageService, "redisChatMemoryStore", memoryStore);

        replayProvider = new CsChatMemoryReplayProvider();
        ReflectionTestUtils.setField(replayProvider, "csMessageMapper", csMessageMapper);
    }

    @AfterEach
    void cleanup() {
        CsVisitorContext.clear();
    }

    @Test
    void issueVisitorCreatesTokenAndCachesToRedis() {
        when(csCustomerService.save(any(CsCustomer.class))).thenAnswer(inv -> {
            CsCustomer c = inv.getArgument(0);
            c.setId(42L);
            return true;
        });
        when(csCustomerService.toResp(any(CsCustomer.class), eq(true))).thenAnswer(inv -> {
            CsCustomer c = inv.getArgument(0);
            CsVisitorResp r = new CsVisitorResp();
            r.setCustomerUuid(c.getUuid());
            r.setVisitorToken(c.getVisitorToken());
            r.setChannel(c.getChannel());
            r.setVipLevel(c.getVipLevel());
            return r;
        });

        CsVisitorAuthReq req = new CsVisitorAuthReq();
        req.setChannel("WIDGET");
        CsVisitorResp resp = visitorAuthService.issueOrResumeVisitor(req);

        assertNotNull(resp.getCustomerUuid());
        assertEquals(32, resp.getCustomerUuid().length());
        assertNotNull(resp.getVisitorToken());
        assertEquals(32, resp.getVisitorToken().length());
        assertEquals("WIDGET", resp.getChannel());
        verify(valueOps).set(eq(CsVisitorAuthService.buildRedisKey(resp.getVisitorToken())),
                anyString(), eq(CsVisitorAuthService.VISITOR_TOKEN_TTL));
    }

    @Test
    void bindExternalBuyerCopiesDemoProfileAndRefreshesRedis() {
        CsVisitorPrincipal current = CsVisitorPrincipal.builder()
                .customerId(42L)
                .customerUuid("019b8500999970008000000000000001")
                .visitorToken("tok123")
                .nickname("访客_000001")
                .vipLevel("NORMAL")
                .channel("WEB")
                .build();
        CsVisitorContext.setCurrentVisitor(current);

        CsCustomer customer = new CsCustomer();
        customer.setId(42L);
        customer.setUuid("019b8500999970008000000000000001");
        customer.setVisitorToken("tok123");
        customer.setChannel("WEB");

        CsCustomer demoVip = new CsCustomer();
        demoVip.setId(4L);
        demoVip.setUuid("019b8500040070008000000000000004");
        demoVip.setExternalBuyerId("BUYER_1004");
        demoVip.setNickname("顾明哲");
        demoVip.setPhoneMasked("135****8888");
        demoVip.setVipLevel("VIP");
        demoVip.setTags(JsonUtil.toJsonNode("[\"黑卡VIP\"]"));

        when(csCustomerService.findActiveByUuid(customer.getUuid())).thenReturn(customer);
        when(csCustomerService.findDemoTemplateByExternalBuyerId("BUYER_1004")).thenReturn(demoVip);
        when(csCustomerService.updateById(any(CsCustomer.class))).thenReturn(true);
        when(csCustomerService.toResp(any(CsCustomer.class), eq(false))).thenAnswer(inv -> {
            CsCustomer c = inv.getArgument(0);
            CsVisitorResp r = new CsVisitorResp();
            r.setCustomerUuid(c.getUuid());
            r.setExternalBuyerId(c.getExternalBuyerId());
            r.setNickname(c.getNickname());
            r.setVipLevel(c.getVipLevel());
            return r;
        });

        CsBindBuyerReq bindReq = new CsBindBuyerReq();
        bindReq.setExternalBuyerId("BUYER_1004");
        CsVisitorResp updated = visitorAuthService.bindExternalBuyer(bindReq);

        assertEquals("BUYER_1004", updated.getExternalBuyerId());
        assertEquals("顾明哲", updated.getNickname());
        assertEquals("VIP", updated.getVipLevel());
        assertEquals("BUYER_1004", CsVisitorContext.requireBoundBuyerId());
        verify(valueOps).set(eq("cs:visitor:token:tok123"), anyString(), any(Duration.class));
    }

    @Test
    void messagePersistenceEnforcesSessionOwnershipAndClosedGuard() {
        CsVisitorContext.setCurrentVisitor(CsVisitorPrincipal.builder()
                .customerId(100L)
                .customerUuid("019b8500040070008000000000000001")
                .build());

        // Session owned by another customer -> rejected
        CsSession foreignSession = new CsSession();
        foreignSession.setId(9L);
        foreignSession.setUuid("019b8500070070008000000000000009");
        foreignSession.setCustomerId(200L);
        foreignSession.setStatus(CsSessionStatusEnum.AI_SERVING.getValue());
        when(csSessionMapper.selectOne(any(Wrapper.class))).thenReturn(foreignSession);

        CsMessageSendReq sendReq = new CsMessageSendReq();
        sendReq.setContent("你好，查一下订单");
        assertThrows(BaseException.class, () -> csMessageService.sendCustomerMessage(foreignSession.getUuid(), sendReq));

        // Own closed session -> rejected
        CsSession closedSession = new CsSession();
        closedSession.setId(10L);
        closedSession.setUuid("019b8500070070008000000000000010");
        closedSession.setCustomerId(100L);
        closedSession.setStatus(CsSessionStatusEnum.CLOSED.getValue());
        when(csSessionMapper.selectOne(any(Wrapper.class))).thenReturn(closedSession);
        assertThrows(BaseException.class, () -> csMessageService.sendCustomerMessage(closedSession.getUuid(), sendReq));

        // Own active session -> persisted & appended to Redis short-term memory
        CsSession activeSession = new CsSession();
        activeSession.setId(11L);
        activeSession.setUuid("019b8500070070008000000000000011");
        activeSession.setCustomerId(100L);
        activeSession.setStatus(CsSessionStatusEnum.AI_SERVING.getValue());
        when(csSessionMapper.selectOne(any(Wrapper.class))).thenReturn(activeSession);
        when(csMessageMapper.insert(any(CsMessage.class))).thenReturn(1);
        when(csSessionMapper.updateById(any(CsSession.class))).thenReturn(1);

        CsMessageResp saved = csMessageService.sendCustomerMessage(activeSession.getUuid(), sendReq);
        assertEquals(activeSession.getUuid(), saved.getSessionUuid());
        assertEquals(CsSenderTypeEnum.CUSTOMER.getValue(), saved.getSenderType());
        assertEquals("TEXT", saved.getMsgType());
        assertEquals("你好，查一下订单", saved.getContent());
        verify(memoryStore).appendMessage(eq(activeSession.getUuid()), any(UserMessage.class));
    }

    @Test
    void replayProviderRestoresMessagesChronologically() {
        CsMessage newest = new CsMessage();
        newest.setId(3L);
        newest.setSenderType(CsSenderTypeEnum.AGENT.getValue());
        newest.setContent("人工坐席已为您登记催件");

        CsMessage middle = new CsMessage();
        middle.setId(2L);
        middle.setSenderType(CsSenderTypeEnum.CUSTOMER.getValue());
        middle.setContent("我的快递滞留了");

        CsMessage oldest = new CsMessage();
        oldest.setId(1L);
        oldest.setSenderType(CsSenderTypeEnum.AI.getValue());
        oldest.setContent("您好，请问有什么可以帮您？");

        // Mapper returns DESC order; replay provider reverses to ASC
        when(csMessageMapper.selectList(any(Wrapper.class))).thenReturn(List.of(newest, middle, oldest));

        List<ChatMessage> replayed = replayProvider.replay("019b8500070070008000000000000001");
        assertEquals(3, replayed.size());
        assertInstanceOf(AiMessage.class, replayed.get(0));
        assertInstanceOf(UserMessage.class, replayed.get(1));
        assertInstanceOf(AiMessage.class, replayed.get(2));
        assertTrue(((UserMessage) replayed.get(1)).singleText().contains("滞留"));
    }

    @Test
    void csExternalDtosNeverExposeDatabaseAutoIncrementId() {
        List<Class<?>> dtoClasses = List.of(
                CsVisitorResp.class,
                CsDemoBuyerResp.class,
                CsBotPublicResp.class,
                CsSessionResp.class,
                CsMessageResp.class
        );
        for (Class<?> clazz : dtoClasses) {
            for (Field field : clazz.getDeclaredFields()) {
                String name = field.getName();
                assertFalse(name.equals("id"), clazz.getSimpleName() + " must not expose id");
                if (name.endsWith("Id")) {
                    assertEquals("externalBuyerId", name,
                            clazz.getSimpleName() + " must not expose internal DB FK field: " + name);
                }
            }
        }
    }
}
