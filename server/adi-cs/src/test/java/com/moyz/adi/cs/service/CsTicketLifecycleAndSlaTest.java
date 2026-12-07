package com.moyz.adi.cs.service;

import com.moyz.adi.common.entity.User;
import com.moyz.adi.common.enums.UserRoleEnum;
import com.moyz.adi.common.exception.BaseException;
import com.moyz.adi.common.util.JsonUtil;
import com.moyz.adi.cs.auth.CsVisitorPrincipal;
import com.moyz.adi.cs.dto.CsMessageResp;
import com.moyz.adi.cs.dto.CsTicketCreateReq;
import com.moyz.adi.cs.dto.CsTicketDetailResp;
import com.moyz.adi.cs.dto.CsTicketReplyReq;
import com.moyz.adi.cs.dto.CsTicketResp;
import com.moyz.adi.cs.dto.CsTicketUpdateStatusReq;
import com.moyz.adi.cs.entity.CsAgentProfile;
import com.moyz.adi.cs.entity.CsCustomer;
import com.moyz.adi.cs.entity.CsMessage;
import com.moyz.adi.cs.entity.CsSession;
import com.moyz.adi.cs.entity.CsTicket;
import com.moyz.adi.cs.entity.CsTicketLog;
import com.moyz.adi.cs.enums.CsTicketStatusEnum;
import com.moyz.adi.cs.mapper.CsMessageMapper;
import com.moyz.adi.cs.mapper.CsSessionMapper;
import com.moyz.adi.cs.mapper.CsTicketLogMapper;
import com.moyz.adi.cs.mapper.CsTicketMapper;
import com.moyz.adi.cs.ws.CsWsEventType;
import com.moyz.adi.cs.ws.CsWsFrame;
import com.moyz.adi.cs.ws.CsWsRedisBroadcaster;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.node.ObjectNode;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * Phase 5 工单全生命周期、3 大建单入口、买家实时推送与 SLA 巡检测试。
 */
class CsTicketLifecycleAndSlaTest {

    private CsTicketMapper ticketMapper;
    private CsTicketLogMapper ticketLogMapper;
    private CsSessionMapper sessionMapper;
    private CsMessageMapper messageMapper;
    private CsCustomerService customerService;
    private CsMessageService messageService;
    private CsAgentProfileService agentProfileService;
    private CsWsRedisBroadcaster wsBroadcaster;
    private CsTicketService ticketService;

    private final List<CsTicketLog> persistedLogs = new ArrayList<>();
    private final AtomicLong idSeq = new AtomicLong(100);

    @BeforeEach
    void setUp() {
        ticketMapper = mock(CsTicketMapper.class);
        ticketLogMapper = mock(CsTicketLogMapper.class);
        sessionMapper = mock(CsSessionMapper.class);
        messageMapper = mock(CsMessageMapper.class);
        customerService = mock(CsCustomerService.class);
        messageService = mock(CsMessageService.class);
        agentProfileService = mock(CsAgentProfileService.class);
        wsBroadcaster = mock(CsWsRedisBroadcaster.class);

        ticketService = new CsTicketService();
        ReflectionTestUtils.setField(ticketService, "baseMapper", ticketMapper);
        ReflectionTestUtils.setField(ticketService, "csTicketLogMapper", ticketLogMapper);
        ReflectionTestUtils.setField(ticketService, "csSessionMapper", sessionMapper);
        ReflectionTestUtils.setField(ticketService, "csMessageMapper", messageMapper);
        ReflectionTestUtils.setField(ticketService, "csCustomerService", customerService);
        ReflectionTestUtils.setField(ticketService, "csMessageService", messageService);
        ReflectionTestUtils.setField(ticketService, "csAgentProfileService", agentProfileService);
        ReflectionTestUtils.setField(ticketService, "wsBroadcaster", wsBroadcaster);

        persistedLogs.clear();
        when(ticketMapper.insert(any(CsTicket.class))).thenAnswer(inv -> {
            CsTicket t = inv.getArgument(0);
            t.setId(idSeq.incrementAndGet());
            return 1;
        });
        when(ticketMapper.updateById(any(CsTicket.class))).thenReturn(1);
        when(ticketLogMapper.insert(any(CsTicketLog.class))).thenAnswer(inv -> {
            CsTicketLog l = inv.getArgument(0);
            l.setId(idSeq.incrementAndGet());
            persistedLogs.add(l);
            return 1;
        });
        when(ticketLogMapper.selectList(any())).thenAnswer(inv -> new ArrayList<>(persistedLogs));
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
    }

    @Test
    void customerOfflineTicketCreationAndFullStateMachineFlowWithRealtimePush() {
        CsSession session = new CsSession();
        session.setId(10L);
        session.setUuid("sess_uuid_01");
        session.setCustomerId(1L);
        session.setCustomerUuid("cust_uuid_01");
        session.setSkillGroup("AFTER_SALE");
        session.setContextOrderNo("ORD202611280008");
        when(sessionMapper.selectOne(any())).thenReturn(session);
        when(messageMapper.selectList(any())).thenReturn(List.of());

        CsVisitorPrincipal visitor = CsVisitorPrincipal.builder()
                .customerId(1L)
                .customerUuid("cust_uuid_01")
                .externalBuyerId("BUYER_1003")
                .nickname("苏晚晴")
                .vipLevel("GOLD")
                .build();

        // Entry 1: Customer offline / queue-timeout leave message ticket
        CsTicketCreateReq createReq = CsTicketCreateReq.builder()
                .sessionUuid("sess_uuid_01")
                .category("LOGISTICS")
                .priority("P1")
                .title("咖啡机快递滞留超48小时")
                .description("圆通单号停留在杭州转运中心")
                .build();
        CsTicketDetailResp created = ticketService.createTicketForCustomer(visitor, createReq);
        assertNotNull(created.getTicket());
        assertEquals("OPEN", created.getTicket().getStatus());
        assertEquals("CUSTOMER_OFFLINE", created.getTicket().getSource());
        assertEquals("ORD202611280008", created.getTicket().getOrderNo());
        assertNotNull(created.getTicket().getSlaDeadline());

        // Verify real-time WebSocket push (MSG_NEW + TICKET_UPDATED) sent to customer
        verify(wsBroadcaster, atLeastOnce()).sendToCustomer(eq("cust_uuid_01"), any(CsWsFrame.class));

        // Prepare stored ticket for subsequent transitions
        CsTicket stored = new CsTicket();
        stored.setId(101L);
        stored.setUuid(created.getTicket().getUuid());
        stored.setTicketNo(created.getTicket().getTicketNo());
        stored.setSessionId(10L);
        stored.setSessionUuid("sess_uuid_01");
        stored.setCustomerId(1L);
        stored.setCustomerUuid("cust_uuid_01");
        stored.setBuyerId("BUYER_1003");
        stored.setOrderNo("ORD202611280008");
        stored.setSource("CUSTOMER_OFFLINE");
        stored.setCategory("LOGISTICS");
        stored.setPriority("P1");
        stored.setStatus("OPEN");
        stored.setTitle(created.getTicket().getTitle());
        stored.setSlaDeadline(created.getTicket().getSlaDeadline());
        stored.setSlaBreached(false);
        when(ticketMapper.selectOne(any())).thenReturn(stored);

        User agent = new User();
        agent.setId(50L);
        agent.setUuid("agent_uuid_01");
        agent.setName("林小满");
        agent.setRole(UserRoleEnum.AGENT.getValue());

        // OPEN -> IN_PROGRESS -> PENDING_CUSTOMER
        CsTicketUpdateStatusReq toInProgress = new CsTicketUpdateStatusReq();
        toInProgress.setStatus("IN_PROGRESS");
        toInProgress.setRemark("已联系快递网点核实包裹状态");
        ticketService.updateTicketStatus(agent, stored.getUuid(), toInProgress);
        assertEquals("IN_PROGRESS", stored.getStatus());

        CsTicketUpdateStatusReq toPending = new CsTicketUpdateStatusReq();
        toPending.setStatus("PENDING_CUSTOMER");
        toPending.setRemark("请确认是否需要补发一台新机");
        ticketService.updateTicketStatus(agent, stored.getUuid(), toPending);
        assertEquals("PENDING_CUSTOMER", stored.getStatus());

        // Customer reply automatically transitions PENDING_CUSTOMER -> IN_PROGRESS
        CsTicketReplyReq buyerReply = new CsTicketReplyReq();
        buyerReply.setContent("同意补发，请尽快安排顺丰发货");
        ticketService.customerReplyTicket(visitor, stored.getUuid(), buyerReply);
        assertEquals("IN_PROGRESS", stored.getStatus());

        // IN_PROGRESS -> RESOLVED -> CLOSED
        CsTicketUpdateStatusReq toResolved = new CsTicketUpdateStatusReq();
        toResolved.setStatus("RESOLVED");
        toResolved.setResolution("已通过顺丰加急补发新机并赠送20元延误券");
        ticketService.updateTicketStatus(agent, stored.getUuid(), toResolved);
        assertEquals("RESOLVED", stored.getStatus());
        assertNotNull(stored.getResolvedAt());

        CsTicketUpdateStatusReq toClosed = new CsTicketUpdateStatusReq();
        toClosed.setStatus("CLOSED");
        ticketService.updateTicketStatus(agent, stored.getUuid(), toClosed);
        assertEquals("CLOSED", stored.getStatus());
        assertNotNull(stored.getClosedAt());

        // Invalid transition from terminal CLOSED must be rejected
        CsTicketUpdateStatusReq invalidReopen = new CsTicketUpdateStatusReq();
        invalidReopen.setStatus("IN_PROGRESS");
        assertThrows(BaseException.class, () -> ticketService.updateTicketStatus(agent, stored.getUuid(), invalidReopen));
    }

    @Test
    void agentTransferAndAiEscalationPreserveAttachments() {
        CsSession session = new CsSession();
        session.setId(22L);
        session.setUuid("sess_uuid_22");
        session.setCustomerId(2L);
        session.setCustomerUuid("cust_uuid_02");
        session.setContextOrderNo("ORD202612020011");
        session.setAiSummary("VIP买家降噪耳机外箱破损，金额¥1299");
        when(sessionMapper.selectOne(any())).thenReturn(session);

        CsCustomer customer = new CsCustomer();
        customer.setId(2L);
        customer.setUuid("cust_uuid_02");
        customer.setExternalBuyerId("BUYER_1004");
        customer.setNickname("顾明哲");
        when(customerService.findActiveByUuid("cust_uuid_02")).thenReturn(customer);

        CsMessage imgMsg = new CsMessage();
        ObjectNode imgPayload = JsonUtil.createObjectNode();
        imgPayload.put("imageUrl", "/cs/api/files/public/damage_photo_01.jpg");
        imgMsg.setPayload(imgPayload);
        when(messageMapper.selectList(any())).thenReturn(List.of(imgMsg));

        User agent = new User();
        agent.setId(51L);
        agent.setUuid("agent_uuid_02");
        agent.setName("陈悦");
        agent.setRole(UserRoleEnum.AGENT.getValue());
        CsAgentProfile prof = new CsAgentProfile();
        prof.setUserId(51L);
        prof.setUserUuid("agent_uuid_02");
        prof.setDisplayName("VIP专席陈悦");
        when(agentProfileService.findByUserId(51L)).thenReturn(prof);

        // Entry 3: Agent workbench one-click transfer brings in session image attachments
        CsTicketDetailResp agentTicket = ticketService.createTicketFromAgent(agent, "sess_uuid_22",
                CsTicketCreateReq.builder().category("REFUND").priority("P2").title("VIP耳机破损理赔").build());
        assertEquals("AGENT_TRANSFER", agentTicket.getTicket().getSource());
        assertEquals("ASSIGNED", agentTicket.getTicket().getStatus());
        assertEquals("VIP专席陈悦", agentTicket.getTicket().getAssigneeName());
        assertTrue(agentTicket.getTicket().getAttachments().contains("/cs/api/files/public/damage_photo_01.jpg"));

        // Entry 2: AI complex after-sale auto-escalation ticket
        CsTicketResp aiTicket = ticketService.createTicketFromAiEscalation(
                session, 2L, "cust_uuid_02", "BUYER_1004", "ORD202612020011", "AS202612070001",
                "REFUND", "P1", "AI复杂售后复核", "金额超过¥500阈值", List.of("/cs/api/files/public/evidence_02.jpg"));
        assertEquals("AI_ESCALATION", aiTicket.getSource());
        assertEquals("AS202612070001", aiTicket.getAfterSaleNo());
        assertEquals(2, aiTicket.getAttachments().size());
    }

    @Test
    void slaPatrolMarksBreachedAndNearDeadlineTicketsAndBroadcastsAlert() {
        CsTicket breached = new CsTicket();
        breached.setId(201L);
        breached.setUuid("tkt_breach_01");
        breached.setTicketNo("TKT20261207BREACH");
        breached.setStatus(CsTicketStatusEnum.IN_PROGRESS.getValue());
        breached.setPriority("P1");
        breached.setAssigneeUuid("agent_uuid_01");
        breached.setSlaDeadline(LocalDateTime.now().minusMinutes(15));
        breached.setSlaBreached(false);

        CsTicket warning = new CsTicket();
        warning.setId(202L);
        warning.setUuid("tkt_warn_02");
        warning.setTicketNo("TKT20261207WARN");
        warning.setStatus(CsTicketStatusEnum.OPEN.getValue());
        warning.setPriority("P2");
        warning.setSlaDeadline(LocalDateTime.now().plusMinutes(12));
        warning.setSlaBreached(false);
        warning.setSlaWarnedAt(null);

        when(ticketMapper.selectList(any())).thenReturn(List.of(breached, warning));

        int alerted = ticketService.inspectSlaTimeouts();
        assertEquals(2, alerted);
        assertTrue(Boolean.TRUE.equals(breached.getSlaBreached()));
        assertNotNull(breached.getSlaWarnedAt());
        assertFalse(Boolean.TRUE.equals(warning.getSlaBreached()));
        assertNotNull(warning.getSlaWarnedAt());

        ArgumentCaptor<CsWsFrame> frameCaptor = ArgumentCaptor.forClass(CsWsFrame.class);
        verify(wsBroadcaster, times(2)).broadcastToAllAgents(frameCaptor.capture());
        assertTrue(frameCaptor.getAllValues().stream().allMatch(f -> CsWsEventType.TICKET_SLA_ALERT.equals(f.getEvent())));

        // Second patrol run must be idempotent (0 new alerts)
        assertEquals(0, ticketService.inspectSlaTimeouts());
    }
}
