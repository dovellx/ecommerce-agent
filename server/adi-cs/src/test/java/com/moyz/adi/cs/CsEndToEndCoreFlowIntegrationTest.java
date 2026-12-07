package com.moyz.adi.cs;

import com.moyz.adi.common.entity.User;
import com.moyz.adi.common.enums.UserRoleEnum;
import com.moyz.adi.common.memory.shortterm.RedisChatMemoryStore;
import com.moyz.adi.common.util.JsonUtil;
import com.moyz.adi.cs.action.CsActionConfirmReq;
import com.moyz.adi.cs.action.CsActionConfirmResp;
import com.moyz.adi.cs.action.CsActionConfirmService;
import com.moyz.adi.cs.action.CsPendingActionDraft;
import com.moyz.adi.cs.auth.CsVisitorContext;
import com.moyz.adi.cs.auth.CsVisitorPrincipal;
import com.moyz.adi.cs.dto.CsAgentSendMsgReq;
import com.moyz.adi.cs.dto.CsMessageResp;
import com.moyz.adi.cs.dto.CsTicketResp;
import com.moyz.adi.cs.engine.CsSessionContext;
import com.moyz.adi.cs.entity.CsMessage;
import com.moyz.adi.cs.entity.CsSession;
import com.moyz.adi.cs.enums.CsSessionStatusEnum;
import com.moyz.adi.cs.mapper.CsMessageMapper;
import com.moyz.adi.cs.mapper.CsSessionMapper;
import com.moyz.adi.cs.service.CsAgentWorkbenchService;
import com.moyz.adi.cs.service.CsMessageService;
import com.moyz.adi.cs.service.CsTicketService;
import com.moyz.adi.cs.ws.CsWsFrame;
import com.moyz.adi.cs.ws.CsWsRedisBroadcaster;
import com.moyz.adi.ecommerce.dto.AfterSaleEligibilityResult;
import com.moyz.adi.ecommerce.dto.CreateAfterSaleCmd;
import com.moyz.adi.ecommerce.dto.EcAfterSaleDto;
import com.moyz.adi.ecommerce.dto.EcOrderDto;
import com.moyz.adi.ecommerce.enums.EcAfterSaleTypeEnum;
import com.moyz.adi.ecommerce.port.EcommerceActionPort;
import com.moyz.adi.ecommerce.port.EcommerceQueryPort;
import dev.langchain4j.data.message.AiMessage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 端到端核心业务链路集成测试（覆盖：高风险大额售后二次确认 -> AI 自动升级建单 -> 幂等重放 -> 坐席实时回复同步 Redis 记忆）。
 */
class CsEndToEndCoreFlowIntegrationTest {

    @AfterEach
    void tearDown() {
        CsVisitorContext.clear();
    }

    @Test
    @SuppressWarnings("unchecked")
    void highRiskAfterSaleConfirmAutoEscalatesTicketAndAgentReplySyncsMemory() {
        // 1. Setup in-memory Redis store mock for action confirmation
        Map<String, String> kvStore = new ConcurrentHashMap<>();
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOps = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        doAnswer(inv -> {
            kvStore.put(inv.getArgument(0), inv.getArgument(1));
            return null;
        }).when(valueOps).set(anyString(), anyString(), any(Duration.class));
        when(valueOps.get(anyString())).thenAnswer(inv -> kvStore.get(inv.getArgument(0)));
        when(valueOps.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenReturn(true);
        when(redisTemplate.delete(anyString())).thenReturn(true);

        EcommerceQueryPort queryPort = mock(EcommerceQueryPort.class);
        EcommerceActionPort actionPort = mock(EcommerceActionPort.class);
        CsMessageMapper messageMapper = mock(CsMessageMapper.class);
        CsSessionMapper sessionMapper = mock(CsSessionMapper.class);
        CsMessageService messageService = mock(CsMessageService.class);
        RedisChatMemoryStore memoryStore = mock(RedisChatMemoryStore.class);
        CsTicketService ticketService = mock(CsTicketService.class);
        CsWsRedisBroadcaster wsBroadcaster = mock(CsWsRedisBroadcaster.class);

        CsSession session = new CsSession();
        session.setId(88L);
        session.setUuid("e2e_sess_88");
        session.setCustomerId(4L);
        session.setCustomerUuid("cust_vip_4");
        session.setStatus(CsSessionStatusEnum.AGENT_SERVING.getValue());
        session.setAssignedAgentId(50L);
        session.setAssignedAgentUuid("agent_50");
        session.setSkillGroup("VIP");
        when(sessionMapper.selectById(88L)).thenReturn(session);
        when(sessionMapper.selectOne(any())).thenReturn(session);
        when(messageMapper.insert(any(CsMessage.class))).thenReturn(1);
        when(messageService.toResp(any(CsMessage.class))).thenAnswer(inv -> {
            CsMessage m = inv.getArgument(0);
            CsMessageResp r = new CsMessageResp();
            r.setUuid(m.getUuid());
            r.setSessionUuid(m.getSessionUuid());
            r.setSenderType(m.getSenderType());
            r.setMsgType(m.getMsgType());
            r.setContent(m.getContent());
            r.setPayload(m.getPayload());
            return r;
        });

        EcOrderDto vipOrder = new EcOrderDto();
        vipOrder.setOrderNo("ORD202612020011");
        vipOrder.setStatus("DELIVERED");
        vipOrder.setPayAmount(new BigDecimal("1299.00"));
        when(queryPort.getBuyerOrderDetail("BUYER_1004", "ORD202612020011")).thenReturn(vipOrder);
        when(queryPort.checkAfterSaleEligibility(eq("BUYER_1004"), eq("ORD202612020011"), eq(EcAfterSaleTypeEnum.RETURN_REFUND), any()))
                .thenReturn(AfterSaleEligibilityResult.builder()
                        .orderNo("ORD202612020011")
                        .eligible(true)
                        .requiresHumanReview(true)
                        .highValueOrder(true)
                        .maxRefundAmount(new BigDecimal("1299.00"))
                        .reasons(List.of("退款金额超过 ¥500 需人工复核"))
                        .build());

        EcAfterSaleDto createdAs = new EcAfterSaleDto();
        createdAs.setUuid("as_uuid_e2e");
        createdAs.setAfterSaleNo("AS20261207E2E");
        createdAs.setOrderNo("ORD202612020011");
        createdAs.setStatus("PENDING_REVIEW");
        createdAs.setRefundAmount(new BigDecimal("1299.00"));
        when(actionPort.createAfterSale(eq("BUYER_1004"), any(CreateAfterSaleCmd.class))).thenReturn(createdAs);

        CsTicketResp autoTicket = CsTicketResp.builder()
                .uuid("tkt_uuid_e2e")
                .ticketNo("TKT20261207E2E")
                .source("AI_ESCALATION")
                .status("OPEN")
                .build();
        when(ticketService.createTicketFromAiEscalation(
                any(), eq(4L), eq("cust_vip_4"), eq("BUYER_1004"),
                eq("ORD202612020011"), eq("AS20261207E2E"),
                eq("REFUND"), eq("P2"), anyString(), anyString(), any()))
                .thenReturn(autoTicket);

        CsActionConfirmService confirmService = new CsActionConfirmService();
        ReflectionTestUtils.setField(confirmService, "stringRedisTemplate", redisTemplate);
        ReflectionTestUtils.setField(confirmService, "ecommerceQueryPort", queryPort);
        ReflectionTestUtils.setField(confirmService, "ecommerceActionPort", actionPort);
        ReflectionTestUtils.setField(confirmService, "csMessageMapper", messageMapper);
        ReflectionTestUtils.setField(confirmService, "csSessionMapper", sessionMapper);
        ReflectionTestUtils.setField(confirmService, "csMessageService", messageService);
        ReflectionTestUtils.setField(confirmService, "redisChatMemoryStore", memoryStore);
        ReflectionTestUtils.setField(confirmService, "csTicketService", ticketService);

        CsVisitorPrincipal vipVisitor = CsVisitorPrincipal.builder()
                .customerId(4L)
                .customerUuid("cust_vip_4")
                .externalBuyerId("BUYER_1004")
                .nickname("顾明哲")
                .vipLevel("VIP")
                .build();
        CsVisitorContext.setCurrentVisitor(vipVisitor);

        CsSessionContext ctx = CsSessionContext.builder()
                .session(session)
                .visitor(vipVisitor)
                .imageUrls(List.of("/cs/api/files/public/earphone_broken.jpg"))
                .build();

        // Step A: Prepare high-risk after-sale confirm draft (does NOT write DB yet)
        CsPendingActionDraft draft = confirmService.prepareAfterSaleDraft(
                ctx, "ORD202612020011", EcAfterSaleTypeEnum.RETURN_REFUND, "外箱压损耳机划痕", new BigDecimal("1299.00"),
                List.of("/cs/api/files/public/earphone_broken.jpg"), "视觉核验：耳机外壳存在明显划痕",
                new BigDecimal("500.00"));
        assertEquals("HIGH", draft.getRiskLevel());
        assertTrue(draft.isSuggestTicket());
        verify(actionPort, never()).createAfterSale(any(), any());

        // Step B: Buyer clicks confirm -> executes deterministic after-sale + auto-creates AI_ESCALATION ticket
        CsActionConfirmReq confirmReq = new CsActionConfirmReq();
        confirmReq.setActionToken(draft.getActionToken());
        confirmReq.setDecision("CONFIRM");
        CsActionConfirmResp confirmResp = confirmService.confirmAction(confirmReq);

        assertEquals("EXECUTED", confirmResp.getStatus());
        assertFalse(confirmResp.isIdempotentReplay());
        assertEquals("TKT20261207E2E", confirmResp.getResultData().path("ticketNo").asText());
        assertTrue(confirmResp.getMessage().contains("TKT20261207E2E"));

        // Step C: Duplicate confirm click is strictly idempotent (no duplicate after-sale or ticket)
        CsActionConfirmResp replayResp = confirmService.confirmAction(confirmReq);
        assertTrue(replayResp.isIdempotentReplay());
        verify(actionPort, times(1)).createAfterSale(any(), any());
        verify(ticketService, times(1)).createTicketFromAiEscalation(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any());

        // Step D: Human agent sends real-time reply -> synced into RedisChatMemoryStore & pushed via WS
        CsAgentWorkbenchService workbenchService = new CsAgentWorkbenchService();
        ReflectionTestUtils.setField(workbenchService, "csSessionMapper", sessionMapper);
        ReflectionTestUtils.setField(workbenchService, "csMessageMapper", messageMapper);
        ReflectionTestUtils.setField(workbenchService, "csMessageService", messageService);
        ReflectionTestUtils.setField(workbenchService, "redisChatMemoryStore", memoryStore);
        ReflectionTestUtils.setField(workbenchService, "wsBroadcaster", wsBroadcaster);

        User agent = new User();
        agent.setId(50L);
        agent.setUuid("agent_50");
        agent.setRole(UserRoleEnum.AGENT.getValue());

        CsAgentSendMsgReq agentMsg = new CsAgentSendMsgReq();
        agentMsg.setMsgType("TEXT");
        agentMsg.setContent("您好顾先生，VIP专席已收到您的破损工单，今天为您优先安排顺丰上门取件换新！");
        agentMsg.setPayload(JsonUtil.createObjectNode());

        CsMessageResp sent = workbenchService.sendAgentMessage(agent, "e2e_sess_88", agentMsg);
        assertEquals("AGENT", sent.getSenderType());
        // Once from CsActionConfirmService receipt + once from CsAgentWorkbenchService agent reply
        verify(memoryStore, times(2)).appendMessage(eq("e2e_sess_88"), any(AiMessage.class));
        verify(wsBroadcaster, times(1)).sendToCustomer(eq("cust_vip_4"), any(CsWsFrame.class));
    }
}
