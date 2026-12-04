package com.moyz.adi.cs.tool;

import com.moyz.adi.common.enums.ErrorEnum;
import com.moyz.adi.common.exception.BaseException;
import com.moyz.adi.common.memory.shortterm.RedisChatMemoryStore;
import com.moyz.adi.common.util.JsonUtil;
import com.moyz.adi.cs.action.CsActionConfirmReq;
import com.moyz.adi.cs.action.CsActionConfirmResp;
import com.moyz.adi.cs.action.CsActionConfirmService;
import com.moyz.adi.cs.action.CsPendingActionDraft;
import com.moyz.adi.cs.auth.CsVisitorContext;
import com.moyz.adi.cs.auth.CsVisitorPrincipal;
import com.moyz.adi.cs.engine.CsSessionContext;
import com.moyz.adi.cs.entity.CsBot;
import com.moyz.adi.cs.entity.CsMessage;
import com.moyz.adi.cs.entity.CsSession;
import com.moyz.adi.cs.mapper.CsMessageMapper;
import com.moyz.adi.cs.mapper.CsSessionMapper;
import com.moyz.adi.cs.service.CsMessageService;
import com.moyz.adi.ecommerce.dto.AfterSaleEligibilityResult;
import com.moyz.adi.ecommerce.dto.CreateAfterSaleCmd;
import com.moyz.adi.ecommerce.dto.EcAfterSaleDto;
import com.moyz.adi.ecommerce.dto.EcOrderDto;
import com.moyz.adi.ecommerce.enums.EcAfterSaleTypeEnum;
import com.moyz.adi.ecommerce.port.EcommerceActionPort;
import com.moyz.adi.ecommerce.port.EcommerceQueryPort;
import dev.langchain4j.agent.tool.Tool;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;

import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 电商业务工具安全越权防护 & 写操作二次确认幂等执行单元测试。
 */
class CsToolSecurityAndConfirmTest {

    private Map<String, String> redisStore;
    private StringRedisTemplate redisTemplate;
    private ValueOperations<String, String> valueOps;
    private EcommerceQueryPort queryPort;
    private EcommerceActionPort actionPort;
    private CsMessageMapper csMessageMapper;
    private CsSessionMapper csSessionMapper;
    private CsMessageService csMessageService;
    private RedisChatMemoryStore memoryStore;
    private CsActionConfirmService confirmService;
    private CsToolRegistry toolRegistry;
    private CsEcommerceToolExecutor toolExecutor;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setup() {
        redisStore = new ConcurrentHashMap<>();
        redisTemplate = mock(StringRedisTemplate.class);
        valueOps = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        when(valueOps.get(anyString())).thenAnswer(inv -> redisStore.get(inv.getArgument(0)));
        when(valueOps.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenAnswer(inv -> {
            String key = inv.getArgument(0);
            String val = inv.getArgument(1);
            return redisStore.putIfAbsent(key, val) == null;
        });
        org.mockito.Mockito.doAnswer(inv -> {
            redisStore.put(inv.getArgument(0), inv.getArgument(1));
            return null;
        }).when(valueOps).set(anyString(), anyString(), any(Duration.class));
        when(redisTemplate.delete(anyString())).thenAnswer(inv -> redisStore.remove(inv.getArgument(0)) != null);

        queryPort = mock(EcommerceQueryPort.class);
        actionPort = mock(EcommerceActionPort.class);
        csMessageMapper = mock(CsMessageMapper.class);
        csSessionMapper = mock(CsSessionMapper.class);
        csMessageService = new CsMessageService();
        memoryStore = mock(RedisChatMemoryStore.class);

        confirmService = new CsActionConfirmService();
        ReflectionTestUtils.setField(confirmService, "stringRedisTemplate", redisTemplate);
        ReflectionTestUtils.setField(confirmService, "ecommerceQueryPort", queryPort);
        ReflectionTestUtils.setField(confirmService, "ecommerceActionPort", actionPort);
        ReflectionTestUtils.setField(confirmService, "csMessageMapper", csMessageMapper);
        ReflectionTestUtils.setField(confirmService, "csSessionMapper", csSessionMapper);
        ReflectionTestUtils.setField(confirmService, "csMessageService", csMessageService);
        ReflectionTestUtils.setField(confirmService, "redisChatMemoryStore", memoryStore);

        toolRegistry = new CsToolRegistry();
        toolExecutor = new CsEcommerceToolExecutor();
        ReflectionTestUtils.setField(toolExecutor, "ecommerceQueryPort", queryPort);
        ReflectionTestUtils.setField(toolExecutor, "csActionConfirmService", confirmService);
        ReflectionTestUtils.setField(toolExecutor, "csToolRegistry", toolRegistry);
    }

    @AfterEach
    void cleanup() {
        CsVisitorContext.clear();
    }

    @Test
    void llmExposedToolSignaturesStrictlyForbidBuyerIdAndCustomerIdParameters() {
        int toolMethodCount = 0;
        for (Method method : CsLlmBoundEcommerceTools.class.getDeclaredMethods()) {
            if (!method.isAnnotationPresent(Tool.class)) {
                continue;
            }
            toolMethodCount++;
            for (Parameter p : method.getParameters()) {
                String pName = p.getName().toLowerCase();
                assertFalse(pName.contains("buyerid") || pName.contains("buyer_id")
                                || pName.contains("customerid") || pName.contains("customer_id"),
                        "LLM @Tool method " + method.getName() + " MUST NEVER accept buyerId/customerId parameter: " + p.getName());
            }
        }
        assertEquals(9, toolMethodCount);

        for (CsToolDescriptor descriptor : toolRegistry.listAll()) {
            for (String param : descriptor.getLlmParameters()) {
                String lower = param.toLowerCase();
                assertFalse(lower.contains("buyer") || lower.contains("customer"),
                        "Tool descriptor " + descriptor.getToolCode() + " must not expose buyer/customer param: " + param);
            }
        }
    }

    @Test
    void crossBuyerOrderQueryIsBlockedBecauseBuyerIdIsInjectedFromServerSessionContext() {
        CsSessionContext buyer1001Ctx = buildContext(101L, "BUYER_1001", "NORMAL", null);

        when(queryPort.getBuyerOrderDetail("BUYER_1001", "ORD202612040005"))
                .thenThrow(new BaseException(ErrorEnum.A_DATA_NOT_FOUND.getCode(), "未找到归属当前买家的订单: ORD202612040005"));

        List<CsToolCallRecord> audit = new ArrayList<>();
        CsLlmBoundEcommerceTools llmTools = toolExecutor.bindForSession(buyer1001Ctx, audit);

        // Even via the LLM tool surface, BUYER_1001 can ONLY query with server-side buyerId="BUYER_1001"
        assertThrows(BaseException.class, () -> llmTools.getOrderDetail("ORD202612040005"));
        verify(queryPort).getBuyerOrderDetail("BUYER_1001", "ORD202612040005");
        assertEquals(1, audit.size());
        assertFalse(audit.get(0).isSuccess());
    }

    @Test
    void anonymousVisitorAndDisabledBotToolAreRejected() {
        CsSessionContext anonCtx = buildContext(101L, null, "NORMAL", null);
        assertThrows(BaseException.class, () -> toolExecutor.listBuyerOrders(anonCtx, null, 5, new ArrayList<>()));

        // Bot with restricted tool_codes cannot call prepare_cancel_order
        CsBot restrictedBot = new CsBot();
        restrictedBot.setId(1L);
        restrictedBot.setToolCodes(JsonUtil.toJsonNode("[\"search_products\"]"));
        CsSessionContext restrictedCtx = buildContext(101L, "BUYER_1001", "NORMAL", restrictedBot);
        assertThrows(BaseException.class, () -> toolExecutor.prepareCancelOrder(restrictedCtx, "ORD202612040001", "不想要了", new ArrayList<>()));
    }

    @Test
    void writeDraftDoesNotMutateDatabaseAndConfirmExecutesIdempotentlyOnce() {
        CsSessionContext ctx = buildContext(101L, "BUYER_1001", "NORMAL", null);
        when(queryPort.checkAfterSaleEligibility("BUYER_1001", "ORD202612010003", EcAfterSaleTypeEnum.RETURN_REFUND, null))
                .thenReturn(AfterSaleEligibilityResult.builder()
                        .orderNo("ORD202612010003")
                        .orderStatus("DELIVERED")
                        .eligible(true)
                        .within7Days(true)
                        .support7DayReturn(true)
                        .highValueOrder(false)
                        .requiresHumanReview(false)
                        .maxRefundAmount(new BigDecimal("369.00"))
                        .reasons(List.of())
                        .build());

        // Step 1: prepareAfterSale ONLY creates Redis draft, NEVER calls actionPort!
        CsPendingActionDraft draft = toolExecutor.prepareAfterSale(
                ctx, "ORD202612010003", EcAfterSaleTypeEnum.RETURN_REFUND, "7天无理由退货",
                null, List.of(), null, new ArrayList<>());
        assertNotNull(draft.getActionToken());
        assertEquals("LOW", draft.getRiskLevel());
        assertFalse(draft.isRequiresHumanReview());
        verify(actionPort, never()).createAfterSale(anyString(), any());

        // Step 2: Cross-buyer hijack attempt with BUYER_1002 fails with A_USER_NOT_AUTH
        CsVisitorContext.setCurrentVisitor(CsVisitorPrincipal.builder()
                .customerId(202L)
                .customerUuid("019b8500040070008000000000000002")
                .externalBuyerId("BUYER_1002")
                .build());
        CsActionConfirmReq hijackReq = new CsActionConfirmReq();
        hijackReq.setActionToken(draft.getActionToken());
        BaseException hijackEx = assertThrows(BaseException.class, () -> confirmService.confirmAction(hijackReq));
        assertEquals(ErrorEnum.A_USER_NOT_AUTH.getCode(), hijackEx.getCode());
        verify(actionPort, never()).createAfterSale(anyString(), any());

        // Step 3: Owner BUYER_1001 confirms -> executes ONCE
        CsVisitorContext.setCurrentVisitor(ctx.getVisitor());
        EcAfterSaleDto createdDto = new EcAfterSaleDto();
        createdDto.setUuid("019b8500aa0070008000000000000099");
        createdDto.setAfterSaleNo("AS202612040099");
        createdDto.setOrderNo("ORD202612010003");
        createdDto.setBuyerId("BUYER_1001");
        createdDto.setStatus("PENDING_REVIEW");
        createdDto.setRefundAmount(new BigDecimal("369.00"));
        when(actionPort.createAfterSale(eq("BUYER_1001"), any(CreateAfterSaleCmd.class))).thenReturn(createdDto);

        CsActionConfirmReq confirmReq = new CsActionConfirmReq();
        confirmReq.setActionToken(draft.getActionToken());
        confirmReq.setDecision("CONFIRM");
        CsActionConfirmResp firstResp = confirmService.confirmAction(confirmReq);

        assertEquals("EXECUTED", firstResp.getStatus());
        assertFalse(firstResp.isIdempotentReplay());
        assertEquals("AS202612040099", firstResp.getResultData().path("afterSaleNo").asText());
        verify(actionPort, times(1)).createAfterSale(eq("BUYER_1001"), any(CreateAfterSaleCmd.class));
        verify(csMessageMapper, times(1)).insert(any(CsMessage.class));

        // Step 4: Duplicate confirm on same actionToken -> idempotent replay, NO second DB write!
        CsActionConfirmResp replayResp = confirmService.confirmAction(confirmReq);
        assertEquals("EXECUTED", replayResp.getStatus());
        assertTrue(replayResp.isIdempotentReplay());
        assertEquals("AS202612040099", replayResp.getResultData().path("afterSaleNo").asText());
        verify(actionPort, times(1)).createAfterSale(eq("BUYER_1001"), any(CreateAfterSaleCmd.class));
    }

    @Test
    void highValueAndOver7DayAfterSaleDraftsAutoFlagHumanReviewAndTicketEscalation() {
        CsSessionContext vipCtx = buildContext(104L, "BUYER_1004", "VIP", null);
        when(queryPort.checkAfterSaleEligibility("BUYER_1004", "ORD202612020011", EcAfterSaleTypeEnum.RETURN_REFUND, null))
                .thenReturn(AfterSaleEligibilityResult.builder()
                        .orderNo("ORD202612020011")
                        .orderStatus("DELIVERED")
                        .eligible(true)
                        .within7Days(true)
                        .support7DayReturn(true)
                        .highValueOrder(true)
                        .requiresHumanReview(true)
                        .maxRefundAmount(new BigDecimal("1299.00"))
                        .reasons(List.of("涉及高额退款（>500.00元），触发高风险规则需人工坐席/工单复核"))
                        .build());

        CsPendingActionDraft draft = toolExecutor.prepareAfterSale(
                vipCtx, "ORD202612020011", EcAfterSaleTypeEnum.RETURN_REFUND, "耳机右耳破损",
                null, List.of("https://cdn.example.com/broken.jpg"), "耳机头梁明显断裂", new ArrayList<>());

        assertEquals("HIGH", draft.getRiskLevel());
        assertTrue(draft.isRequiresHumanReview());
        assertTrue(draft.isSuggestHandoff());
        assertTrue(draft.isSuggestTicket());
        assertTrue(draft.getReason().contains("耳机头梁明显断裂"));
        assertEquals(1, draft.getEvidenceImages().size());
    }

    @Test
    void cancelDecisionMarksDraftCancelledWithoutCallingActionPort() {
        CsSessionContext ctx = buildContext(101L, "BUYER_1001", "NORMAL", null);
        EcOrderDto order = new EcOrderDto();
        order.setUuid("019b8500060070008000000000000001");
        order.setOrderNo("ORD202612040001");
        order.setStatus("PENDING_PAY");
        order.setPayAmount(new BigDecimal("249.00"));
        when(queryPort.getBuyerOrderDetail("BUYER_1001", "ORD202612040001")).thenReturn(order);

        CsPendingActionDraft draft = toolExecutor.prepareCancelOrder(ctx, "ORD202612040001", "拍错了", new ArrayList<>());
        CsVisitorContext.setCurrentVisitor(ctx.getVisitor());

        CsActionConfirmReq cancelReq = new CsActionConfirmReq();
        cancelReq.setActionToken(draft.getActionToken());
        cancelReq.setDecision("CANCEL");
        CsActionConfirmResp resp = confirmService.confirmAction(cancelReq);

        assertEquals("CANCELLED", resp.getStatus());
        assertFalse(resp.isIdempotentReplay());
        verify(actionPort, never()).cancelOrder(anyString(), any());
    }

    private CsSessionContext buildContext(Long customerId, String buyerId, String vipLevel, CsBot customBot) {
        CsSession session = new CsSession();
        session.setId(500L);
        session.setUuid("019b8500070070008000000000000500");
        session.setCustomerId(customerId);
        session.setCustomerUuid("019b8500040070008000000000000" + customerId);

        CsBot bot = customBot != null ? customBot : new CsBot();
        if (customBot == null) {
            bot.setId(1L);
            bot.setUuid("019b8500030070008000000000000001");
            bot.setHandoffPolicy(JsonUtil.toJsonNode("{\"high_value_refund_threshold\": 500}"));
        }

        CsVisitorPrincipal visitor = CsVisitorPrincipal.builder()
                .customerId(customerId)
                .customerUuid(session.getCustomerUuid())
                .externalBuyerId(buyerId)
                .vipLevel(vipLevel)
                .build();

        return CsSessionContext.builder()
                .session(session)
                .bot(bot)
                .visitor(visitor)
                .build();
    }
}
