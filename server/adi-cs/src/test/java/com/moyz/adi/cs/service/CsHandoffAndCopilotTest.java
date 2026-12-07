package com.moyz.adi.cs.service;

import com.moyz.adi.common.entity.User;
import com.moyz.adi.common.enums.UserRoleEnum;
import com.moyz.adi.common.exception.BaseException;
import com.moyz.adi.common.memory.shortterm.RedisChatMemoryStore;
import com.moyz.adi.common.util.JsonUtil;
import com.moyz.adi.cs.dto.CsAgentSendMsgReq;
import com.moyz.adi.cs.dto.CsCopilotSuggestionResp;
import com.moyz.adi.cs.dto.CsMessageResp;
import com.moyz.adi.cs.dto.CsQuickReplySaveReq;
import com.moyz.adi.cs.engine.CsModelResolver;
import com.moyz.adi.cs.entity.CsAgentProfile;
import com.moyz.adi.cs.entity.CsCustomer;
import com.moyz.adi.cs.entity.CsMessage;
import com.moyz.adi.cs.entity.CsSession;
import com.moyz.adi.cs.enums.CsAgentWorkStatusEnum;
import com.moyz.adi.cs.enums.CsSenderTypeEnum;
import com.moyz.adi.cs.enums.CsSessionStatusEnum;
import com.moyz.adi.cs.mapper.CsMessageMapper;
import com.moyz.adi.cs.mapper.CsSessionMapper;
import com.moyz.adi.cs.mapper.CsSessionTransferLogMapper;
import com.moyz.adi.cs.ws.CsWsRedisBroadcaster;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.node.ArrayNode;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class CsHandoffAndCopilotTest {

    @Test
    void vipQueueScoreStrictlyPrioritizesHigherVipTiers() {
        long now = 1_733_539_200_000L;
        double vip = CsHandoffQueueService.computeQueueScore(now, "VIP");
        double gold = CsHandoffQueueService.computeQueueScore(now, "GOLD");
        double silver = CsHandoffQueueService.computeQueueScore(now, "SILVER");
        double normal = CsHandoffQueueService.computeQueueScore(now, "NORMAL");

        assertTrue(vip < gold);
        assertTrue(gold < silver);
        assertTrue(silver < normal);
    }

    @Test
    void routingPrefersFamiliarAgentThenLowestLoad() {
        CsHandoffQueueService queueService = new CsHandoffQueueService();
        CsAgentProfileService profileService = spy(new CsAgentProfileService());
        CsSessionMapper sessionMapper = mock(CsSessionMapper.class);

        ReflectionTestUtils.setField(queueService, "csAgentProfileService", profileService);
        ReflectionTestUtils.setField(queueService, "csSessionMapper", sessionMapper);

        CsAgentProfile a1 = agent(101L, "agent-1", 3, 5, "GENERAL", "AFTER_SALE");
        CsAgentProfile a2 = agent(102L, "agent-2", 1, 5, "GENERAL", "AFTER_SALE");
        doReturn(List.of(a1, a2)).when(profileService).listAvailableOnlineAgents();

        // No history -> picks lowest load (a2)
        when(sessionMapper.selectOne(any())).thenReturn(null);
        CsAgentProfile pickedLowest = queueService.selectBestAgent(500L, "AFTER_SALE");
        assertNotNull(pickedLowest);
        assertEquals(102L, pickedLowest.getUserId());

        // Familiar history with a1 -> picks a1 even though a1 has higher load (still < max)
        CsSession prev = new CsSession();
        prev.setAssignedAgentId(101L);
        when(sessionMapper.selectOne(any())).thenReturn(prev);
        CsAgentProfile pickedFamiliar = queueService.selectBestAgent(500L, "AFTER_SALE");
        assertNotNull(pickedFamiliar);
        assertEquals(101L, pickedFamiliar.getUserId());
    }

    @Test
    void agentMessageSyncsToRedisChatMemoryStoreForAiContinuity() {
        CsAgentWorkbenchService workbench = new CsAgentWorkbenchService();
        CsSessionMapper sessionMapper = mock(CsSessionMapper.class);
        CsMessageMapper messageMapper = mock(CsMessageMapper.class);
        CsMessageService messageService = new CsMessageService();
        RedisChatMemoryStore memoryStore = mock(RedisChatMemoryStore.class);
        CsWsRedisBroadcaster broadcaster = mock(CsWsRedisBroadcaster.class);

        ReflectionTestUtils.setField(workbench, "csSessionMapper", sessionMapper);
        ReflectionTestUtils.setField(workbench, "csMessageMapper", messageMapper);
        ReflectionTestUtils.setField(workbench, "csMessageService", messageService);
        ReflectionTestUtils.setField(workbench, "redisChatMemoryStore", memoryStore);
        ReflectionTestUtils.setField(workbench, "wsBroadcaster", broadcaster);

        CsSession session = new CsSession();
        session.setId(88L);
        session.setUuid("sess-uuid-88");
        session.setCustomerUuid("cust-uuid-88");
        session.setStatus(CsSessionStatusEnum.AGENT_SERVING.getValue());
        session.setAssignedAgentId(21L);
        session.setAssignedAgentUuid("agent-uuid-21");
        when(sessionMapper.selectOne(any())).thenReturn(session);

        User agent = new User();
        agent.setId(21L);
        agent.setUuid("agent-uuid-21");
        agent.setRole(UserRoleEnum.AGENT.getValue());

        CsAgentSendMsgReq req = new CsAgentSendMsgReq();
        req.setMsgType("TEXT");
        req.setContent("您好，我已帮您核实物流，已联系顺丰加急派送。");

        CsMessageResp resp = workbench.sendAgentMessage(agent, "sess-uuid-88", req);
        assertEquals(CsSenderTypeEnum.AGENT.getValue(), resp.getSenderType());
        assertEquals("sess-uuid-88", resp.getSessionUuid());

        ArgumentCaptor<ChatMessage> memCaptor = ArgumentCaptor.forClass(ChatMessage.class);
        verify(memoryStore, times(1)).appendMessage(eq("sess-uuid-88"), memCaptor.capture());
        assertInstanceOf(AiMessage.class, memCaptor.getValue());
        assertTrue(((AiMessage) memCaptor.getValue()).text().contains("加急派送"));
        verify(broadcaster, times(1)).sendToCustomer(eq("cust-uuid-88"), any());
        verify(broadcaster, times(1)).sendToAgent(eq("agent-uuid-21"), any());
    }

    @Test
    void copilotGeneratesSummaryAndCandidateSuggestionsWithOfflineFallback() {
        CsCopilotService copilot = new CsCopilotService();
        CsSessionMapper sessionMapper = mock(CsSessionMapper.class);
        CsMessageMapper messageMapper = mock(CsMessageMapper.class);
        CsCustomerService customerService = mock(CsCustomerService.class);
        CsModelResolver modelResolver = mock(CsModelResolver.class);

        ReflectionTestUtils.setField(copilot, "csSessionMapper", sessionMapper);
        ReflectionTestUtils.setField(copilot, "csMessageMapper", messageMapper);
        ReflectionTestUtils.setField(copilot, "csCustomerService", customerService);
        ReflectionTestUtils.setField(copilot, "csModelResolver", modelResolver);

        when(modelResolver.resolveFastModel(any())).thenReturn(Optional.empty());

        CsSession session = new CsSession();
        session.setId(77L);
        session.setUuid("sess-uuid-77");
        session.setCustomerUuid("cust-uuid-77");
        session.setContextOrderNo("ORD202612020011");
        session.setIntentCategory("AFTER_SALE");
        session.setHandoffReason("HIGH_RISK_AFTER_SALE");

        CsCustomer customer = new CsCustomer();
        customer.setUuid("cust-uuid-77");
        customer.setNickname("顾明哲");
        customer.setVipLevel("VIP");
        customer.setExternalBuyerId("BUYER_1004");
        when(customerService.findActiveByUuid("cust-uuid-77")).thenReturn(customer);

        CsMessage buyerMsg = new CsMessage();
        buyerMsg.setSenderType(CsSenderTypeEnum.CUSTOMER.getValue());
        buyerMsg.setContent("耳机收到破损了，我要申请退货退款");
        when(messageMapper.selectList(any())).thenReturn(List.of(buyerMsg));

        CsCopilotSuggestionResp resp = copilot.generateSummaryAndInitialSuggestions(session);
        assertNotNull(resp);
        assertTrue(resp.getSummary().contains("ORD202612020011"));
        assertTrue(resp.getSummary().contains("顾明哲"));
        assertFalse(resp.getSuggestions().isEmpty());
        assertTrue(resp.getSuggestions().size() <= 3);
        verify(sessionMapper, times(1)).updateById(any(CsSession.class));
    }

    @Test
    void quickReplyScopePreventsAgentFromEditingGlobalTemplates() {
        CsQuickReplyService service = new CsQuickReplyService();
        User agent = new User();
        agent.setId(30L);
        agent.setUuid("agent-30");
        agent.setRole(UserRoleEnum.AGENT.getValue());

        CsQuickReplySaveReq globalReq = new CsQuickReplySaveReq();
        globalReq.setTitle("全局话术");
        globalReq.setContent("测试内容");
        globalReq.setScope("GLOBAL");

        assertThrows(BaseException.class, () -> service.saveOrUpdate(agent, globalReq));
    }

    @Test
    @SuppressWarnings("unchecked")
    void requestHandoffEnqueuesIntoRedisWhenNoOnlineAgents() {
        CsHandoffQueueService queueService = new CsHandoffQueueService();
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ZSetOperations<String, String> zset = mock(ZSetOperations.class);
        when(redis.opsForZSet()).thenReturn(zset);
        when(zset.rank(any(), eq("sess-q-1"))).thenReturn(0L);
        when(zset.zCard(any())).thenReturn(1L);

        CsSessionMapper sessionMapper = mock(CsSessionMapper.class);
        CsSessionTransferLogMapper transferLogMapper = mock(CsSessionTransferLogMapper.class);
        CsCustomerService customerService = mock(CsCustomerService.class);
        CsAgentProfileService profileService = mock(CsAgentProfileService.class);
        CsWsRedisBroadcaster broadcaster = mock(CsWsRedisBroadcaster.class);

        ReflectionTestUtils.setField(queueService, "stringRedisTemplate", redis);
        ReflectionTestUtils.setField(queueService, "csSessionMapper", sessionMapper);
        ReflectionTestUtils.setField(queueService, "transferLogMapper", transferLogMapper);
        ReflectionTestUtils.setField(queueService, "csCustomerService", customerService);
        ReflectionTestUtils.setField(queueService, "csAgentProfileService", profileService);
        ReflectionTestUtils.setField(queueService, "wsBroadcaster", broadcaster);

        when(profileService.listAvailableOnlineAgents()).thenReturn(List.of());
        when(profileService.countOnlineAgents()).thenReturn(0);

        CsCustomer vipCustomer = new CsCustomer();
        vipCustomer.setUuid("cust-vip");
        vipCustomer.setVipLevel("VIP");
        when(customerService.findActiveByUuid("cust-vip")).thenReturn(vipCustomer);

        CsSession session = new CsSession();
        session.setId(91L);
        session.setUuid("sess-q-1");
        session.setCustomerId(9L);
        session.setCustomerUuid("cust-vip");
        session.setStatus(CsSessionStatusEnum.AI_SERVING.getValue());
        session.setSkillGroup("GENERAL");

        var status = queueService.requestHandoff(session, "GENERAL", "EXPLICIT_REQUEST");
        assertEquals(CsSessionStatusEnum.QUEUING.getValue(), status.getStatus());
        assertEquals("VIP", status.getSkillGroup());
        assertEquals(1, status.getPosition());
        assertTrue(status.isSuggestTicket());
        verify(zset, times(1)).add(eq("cs:queue:VIP"), eq("sess-q-1"), anyDouble());
        verify(broadcaster, times(1)).sendToCustomer(eq("cust-vip"), any());
        verify(broadcaster, times(1)).broadcastToAllAgents(any());
    }

    private CsAgentProfile agent(Long userId, String userUuid, int load, int max, String... skills) {
        CsAgentProfile p = new CsAgentProfile();
        p.setUserId(userId);
        p.setUserUuid(userUuid);
        p.setDisplayName("坐席-" + userId);
        p.setWorkStatus(CsAgentWorkStatusEnum.ONLINE.getValue());
        p.setCurrentLoad(load);
        p.setMaxConcurrent(max);
        ArrayNode arr = JsonUtil.createArrayNode();
        for (String s : skills) {
            arr.add(s);
        }
        p.setSkillGroups(arr);
        return p;
    }
}
