package com.moyz.adi.cs.service;

import com.baomidou.mybatisplus.core.toolkit.support.SFunction;
import com.baomidou.mybatisplus.extension.conditions.query.LambdaQueryChainWrapper;
import com.moyz.adi.common.dto.DocumentSegmentQuestionEditReq;
import com.moyz.adi.common.entity.DocumentSegment;
import com.moyz.adi.common.entity.DocumentSegmentQuestion;
import com.moyz.adi.common.entity.KbDocument;
import com.moyz.adi.common.entity.KnowledgeBase;
import com.moyz.adi.common.entity.LLMCallRecord;
import com.moyz.adi.common.entity.User;
import com.moyz.adi.common.enums.SegmentModeEnum;
import com.moyz.adi.common.service.DocumentSegmentManageService;
import com.moyz.adi.common.service.DocumentSegmentService;
import com.moyz.adi.common.service.KbDocumentService;
import com.moyz.adi.common.service.KnowledgeBaseService;
import com.moyz.adi.common.service.LLMCallRecordService;
import com.moyz.adi.common.util.JsonUtil;
import com.moyz.adi.cs.dto.CsAnalyticsOverviewResp;
import com.moyz.adi.cs.dto.CsMissedQuestionClusterResp;
import com.moyz.adi.cs.dto.CsPromoteFaqReq;
import com.moyz.adi.cs.dto.CsPromoteFaqResp;
import com.moyz.adi.cs.entity.CsMessage;
import com.moyz.adi.cs.entity.CsSession;
import com.moyz.adi.cs.entity.CsTicket;
import com.moyz.adi.cs.mapper.CsMessageMapper;
import com.moyz.adi.cs.mapper.CsSessionMapper;
import com.moyz.adi.cs.mapper.CsSessionTransferLogMapper;
import com.moyz.adi.cs.mapper.CsTicketMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * Phase 5 客服运营大盘统计与质检知识飞轮（未命中聚合 → 一键沉淀 FAQ 触发向量索引）测试。
 */
class CsAnalyticsAndFlywheelTest {

    @Test
    @SuppressWarnings("unchecked")
    void analyticsOverviewCalculatesAllCoreKpisAndPerSessionTokenCost() {
        CsSessionMapper sessionMapper = mock(CsSessionMapper.class);
        CsSessionTransferLogMapper transferLogMapper = mock(CsSessionTransferLogMapper.class);
        CsTicketMapper ticketMapper = mock(CsTicketMapper.class);
        LLMCallRecordService llmCallRecordService = mock(LLMCallRecordService.class);

        LocalDateTime now = LocalDateTime.now();
        CsSession aiSession1 = new CsSession();
        aiSession1.setId(1L);
        aiSession1.setStatus("CLOSED");
        aiSession1.setIntentCategory("PRE_SALE");
        aiSession1.setSkillGroup("PRE_SALE");
        aiSession1.setFirstResponseMs(400);
        aiSession1.setCsatScore(5);
        aiSession1.setCreateTime(now.minusMinutes(10));
        aiSession1.setClosedAt(now.minusMinutes(8));

        CsSession aiSession2 = new CsSession();
        aiSession2.setId(2L);
        aiSession2.setStatus("CLOSED");
        aiSession2.setIntentCategory("POLICY_FAQ");
        aiSession2.setSkillGroup("GENERAL");
        aiSession2.setFirstResponseMs(600);
        aiSession2.setCsatScore(4);
        aiSession2.setCreateTime(now.minusMinutes(20));
        aiSession2.setClosedAt(now.minusMinutes(16));

        CsSession handoffSession = new CsSession();
        handoffSession.setId(3L);
        handoffSession.setStatus("CLOSED");
        handoffSession.setAssignedAgentId(50L);
        handoffSession.setHandoffReason("COMPLAINT_ESCALATION");
        handoffSession.setIntentCategory("AFTER_SALE");
        handoffSession.setSkillGroup("AFTER_SALE");
        handoffSession.setFirstResponseMs(800);
        handoffSession.setCsatScore(2);
        handoffSession.setCreateTime(now.minusMinutes(30));
        handoffSession.setClosedAt(now.minusMinutes(24));

        when(sessionMapper.selectList(any())).thenReturn(List.of(aiSession1, aiSession2, handoffSession));
        when(transferLogMapper.selectList(any())).thenReturn(List.of());

        CsTicket resolvedTicket = new CsTicket();
        resolvedTicket.setCategory("REFUND");
        resolvedTicket.setStatus("RESOLVED");
        resolvedTicket.setSlaBreached(false);
        resolvedTicket.setCreateTime(now.minusHours(2));

        CsTicket breachedTicket = new CsTicket();
        breachedTicket.setCategory("LOGISTICS");
        breachedTicket.setStatus("IN_PROGRESS");
        breachedTicket.setSlaBreached(true);
        breachedTicket.setCreateTime(now.minusHours(4));
        when(ticketMapper.selectList(any())).thenReturn(List.of(resolvedTicket, breachedTicket));

        LLMCallRecord llm1 = new LLMCallRecord();
        llm1.setInputTokens(1500);
        llm1.setOutputTokens(600);
        llm1.setRequestTime(now.minusMinutes(5));
        LLMCallRecord llm2 = new LLMCallRecord();
        llm2.setInputTokens(900);
        llm2.setOutputTokens(300);
        llm2.setRequestTime(now.minusMinutes(15));

        LambdaQueryChainWrapper<LLMCallRecord> llmChain = mock(LambdaQueryChainWrapper.class);
        when(llmCallRecordService.lambdaQuery()).thenReturn(llmChain);
        when(llmChain.eq(any(), any())).thenReturn(llmChain);
        when(llmChain.ge(any(), any())).thenReturn(llmChain);
        when(llmChain.list()).thenReturn(List.of(llm1, llm2));

        CsAnalyticsService analyticsService = new CsAnalyticsService();
        ReflectionTestUtils.setField(analyticsService, "csSessionMapper", sessionMapper);
        ReflectionTestUtils.setField(analyticsService, "transferLogMapper", transferLogMapper);
        ReflectionTestUtils.setField(analyticsService, "csTicketMapper", ticketMapper);
        ReflectionTestUtils.setField(analyticsService, "llmCallRecordService", llmCallRecordService);

        CsAnalyticsOverviewResp resp = analyticsService.getOverview(7);
        assertEquals(3, resp.getTotalSessions());
        assertEquals(2, resp.getAiResolvedSessions());
        assertEquals(1, resp.getHandoffSessions());
        assertEquals(66.67, resp.getAiResolutionRate());
        assertEquals(33.33, resp.getHandoffRate());
        assertEquals(600, resp.getAvgFirstResponseMs());
        assertTrue(resp.getAvgHandleTimeSeconds() > 0);
        assertEquals(3.67, resp.getCsatAvgScore());
        assertEquals(3, resp.getCsatTotalCount());
        assertEquals(5, resp.getCsatDistribution().size());
        assertEquals(2, resp.getTotalTickets());
        assertEquals(1, resp.getSlaBreachedTickets());
        assertEquals(50.0, resp.getTicketSlaComplianceRate());
        assertEquals(3300, resp.getTotalTokens());
        assertEquals(1100, resp.getAvgTokensPerSession());
        assertTrue(resp.getCostPerSessionYuan() > 0);
        assertEquals(7, resp.getDailyTrends().size());
    }

    @Test
    @SuppressWarnings("unchecked")
    void missedQuestionClusterAndOneClickPromoteToFaqTriggersIndexing() {
        CsMessageMapper messageMapper = mock(CsMessageMapper.class);
        KnowledgeBaseService kbService = mock(KnowledgeBaseService.class);
        KbDocumentService kbDocService = mock(KbDocumentService.class);
        DocumentSegmentService segService = mock(DocumentSegmentService.class);
        DocumentSegmentManageService segManageService = mock(DocumentSegmentManageService.class);

        LocalDateTime now = LocalDateTime.now();

        // Two similar missed/disliked questions across two sessions + an agent reply
        CsMessage q1 = msg(1L, 10L, "sess_1", "CUSTOMER", "TEXT", "跨境商品破损怎么理赔？", "NONE", false, 0.0, now.minusMinutes(10));
        CsMessage a1 = msg(2L, 10L, "sess_1", "AI", "TEXT", "抱歉暂未找到跨境破损说明。", "DISLIKE", false, 0.21, now.minusMinutes(9));
        CsMessage agent1 = msg(3L, 10L, "sess_1", "AGENT", "TEXT", "跨境商品签收48小时内凭破损照片可享原价赔付或补发。", "NONE", false, 0.0, now.minusMinutes(8));

        CsMessage q2 = msg(4L, 11L, "sess_2", "CUSTOMER", "TEXT", "跨境商品破损怎么理赔", "NONE", false, 0.0, now.minusMinutes(5));
        CsMessage a2 = msg(5L, 11L, "sess_2", "AI", "TEXT", "请联系人工确认。", "NONE", false, 0.30, now.minusMinutes(4));

        when(messageMapper.selectList(any())).thenReturn(List.of(q1, a1, agent1, q2, a2));
        when(messageMapper.selectOne(any())).thenReturn(a2);
        when(messageMapper.updateById(any(CsMessage.class))).thenReturn(1);

        CsQualityInspectionService qaService = new CsQualityInspectionService();
        ReflectionTestUtils.setField(qaService, "csMessageMapper", messageMapper);
        ReflectionTestUtils.setField(qaService, "knowledgeBaseService", kbService);
        ReflectionTestUtils.setField(qaService, "kbDocumentService", kbDocService);
        ReflectionTestUtils.setField(qaService, "documentSegmentService", segService);
        ReflectionTestUtils.setField(qaService, "documentSegmentManageService", segManageService);

        List<CsMissedQuestionClusterResp> clusters = qaService.aggregateMissedQuestions(30, 10);
        assertEquals(1, clusters.size());
        CsMissedQuestionClusterResp top = clusters.get(0);
        assertEquals(2, top.getOccurrenceCount());
        assertEquals(1, top.getDislikeCount());
        assertEquals(2, top.getMissedCount());
        assertTrue(top.getSampleAgentReply().contains("48小时内凭破损照片"));

        // Now promote clustered Q&A to target KB -> triggers DocumentSegmentManageService#saveOrUpdateQuestion (which enqueues vector indexing)
        KnowledgeBase kb = new KnowledgeBase();
        kb.setId(9L);
        kb.setUuid("kb_policy_uuid");
        kb.setTitle("电商客服政策与FAQ知识库");
        when(kbService.getOrThrow("kb_policy_uuid")).thenReturn(kb);

        KbDocument qaDoc = new KbDocument();
        qaDoc.setId(99L);
        qaDoc.setUuid("doc_qa_uuid");
        qaDoc.setKbId(9L);
        qaDoc.setKbUuid("kb_policy_uuid");
        qaDoc.setTitle("电商政策FAQ");
        qaDoc.setSegmentMode(SegmentModeEnum.QA);
        LambdaQueryChainWrapper<KbDocument> docChain = mock(LambdaQueryChainWrapper.class);
        when(kbDocService.lambdaQuery()).thenReturn(docChain);
        when(docChain.eq(any(), any())).thenReturn(docChain);
        when(docChain.orderByDesc(any(SFunction.class))).thenReturn(docChain);
        when(docChain.list()).thenReturn(List.of(qaDoc));

        DocumentSegmentQuestion primarySaved = new DocumentSegmentQuestion();
        primarySaved.setUuid("q_uuid_1");
        primarySaved.setAnswerSegmentId(500L);
        DocumentSegmentQuestion extraSaved = new DocumentSegmentQuestion();
        extraSaved.setUuid("q_uuid_2");
        extraSaved.setAnswerSegmentId(500L);
        when(segManageService.saveOrUpdateQuestion(eq(qaDoc), eq(kb), any(DocumentSegmentQuestionEditReq.class)))
                .thenReturn(primarySaved, extraSaved);

        DocumentSegment answerSeg = new DocumentSegment();
        answerSeg.setId(500L);
        answerSeg.setUuid("seg_answer_uuid_500");
        when(segService.getById(500L)).thenReturn(answerSeg);

        User operator = new User();
        operator.setId(2L);
        operator.setUuid("op_uuid");

        CsPromoteFaqResp promoted = qaService.promoteToFaq(operator, CsPromoteFaqReq.builder()
                .kbUuid("kb_policy_uuid")
                .question(top.getQuestion())
                .extraQuestions(List.of("海淘商品收到碎了怎么办"))
                .answer(top.getSampleAgentReply())
                .sourceSessionUuid(top.getSampleSessionUuid())
                .sourceMessageUuid(top.getSampleAiMessageUuid())
                .build());

        assertTrue(promoted.isIndexingTriggered());
        assertEquals("kb_policy_uuid", promoted.getKbUuid());
        assertEquals("seg_answer_uuid_500", promoted.getAnswerSegmentUuid());
        assertEquals(2, promoted.getQuestionUuids().size());

        ArgumentCaptor<DocumentSegmentQuestionEditReq> qCaptor = ArgumentCaptor.forClass(DocumentSegmentQuestionEditReq.class);
        verify(segManageService, times(2)).saveOrUpdateQuestion(eq(qaDoc), eq(kb), qCaptor.capture());
        assertEquals("跨境商品破损怎么理赔？", qCaptor.getAllValues().get(0).getContent());
        assertEquals(500L, qCaptor.getAllValues().get(1).getAnswerSegmentId());
        assertTrue(a2.getPayload().path("promotedToFaq").asBoolean());
    }

    private CsMessage msg(Long id, Long sessionId, String sessionUuid, String senderType, String msgType,
                          String content, String feedback, boolean hitKb, double score, LocalDateTime time) {
        CsMessage m = new CsMessage();
        m.setId(id);
        m.setUuid("msg_" + id);
        m.setSessionId(sessionId);
        m.setSessionUuid(sessionUuid);
        m.setSenderType(senderType);
        m.setMsgType(msgType);
        m.setContent(content);
        m.setFeedback(feedback);
        m.setIsHitKb(hitKb);
        m.setKbTopScore(BigDecimal.valueOf(score));
        m.setPayload(JsonUtil.createObjectNode());
        m.setCreateTime(time);
        return m;
    }
}
