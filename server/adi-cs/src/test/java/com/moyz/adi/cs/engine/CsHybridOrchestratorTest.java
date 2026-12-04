package com.moyz.adi.cs.engine;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.moyz.adi.common.entity.AiModel;
import com.moyz.adi.common.enums.KbBizCategoryEnum;
import com.moyz.adi.common.languagemodel.AbstractLLMService;
import com.moyz.adi.common.memory.shortterm.RedisChatMemoryStore;
import com.moyz.adi.common.rag.HybridSearchResult;
import com.moyz.adi.common.rag.HybridSearchService;
import com.moyz.adi.common.rag.KeywordSearchHit;
import com.moyz.adi.common.util.JsonUtil;
import com.moyz.adi.cs.action.CsActionConfirmResp;
import com.moyz.adi.cs.action.CsActionConfirmService;
import com.moyz.adi.cs.auth.CsVisitorPrincipal;
import com.moyz.adi.cs.dto.CsChatTurnResp;
import com.moyz.adi.cs.dto.CsMessageResp;
import com.moyz.adi.cs.engine.faq.CsFaqFastScreenService;
import com.moyz.adi.cs.engine.guardrail.CsGuardrailService;
import com.moyz.adi.cs.engine.pipeline.AfterSalePipeline;
import com.moyz.adi.cs.engine.pipeline.InSalePipeline;
import com.moyz.adi.cs.engine.pipeline.PolicyFaqPipeline;
import com.moyz.adi.cs.engine.pipeline.PreSalePipeline;
import com.moyz.adi.cs.engine.postcheck.CsPostCheckService;
import com.moyz.adi.cs.engine.router.CsIntentEnum;
import com.moyz.adi.cs.engine.router.CsIntentRouterService;
import com.moyz.adi.cs.engine.router.IntentRouteResult;
import com.moyz.adi.cs.engine.sop.CsAfterSaleSopEngine;
import com.moyz.adi.cs.engine.sop.CsVisionDamageAnalyzer;
import com.moyz.adi.cs.engine.sop.VisionDamageResult;
import com.moyz.adi.cs.entity.CsBot;
import com.moyz.adi.cs.entity.CsMessage;
import com.moyz.adi.cs.entity.CsSession;
import com.moyz.adi.cs.enums.CsMessageFeedbackEnum;
import com.moyz.adi.cs.enums.CsMessageTypeEnum;
import com.moyz.adi.cs.enums.CsSenderTypeEnum;
import com.moyz.adi.cs.enums.CsSessionStatusEnum;
import com.moyz.adi.cs.mapper.CsMessageMapper;
import com.moyz.adi.cs.mapper.CsSessionMapper;
import com.moyz.adi.cs.memory.CsLongTermMemoryService;
import com.moyz.adi.cs.service.CsMessageService;
import com.moyz.adi.cs.tool.CsEcommerceToolExecutor;
import com.moyz.adi.cs.tool.CsToolRegistry;
import com.moyz.adi.ecommerce.dto.AfterSaleEligibilityResult;
import com.moyz.adi.ecommerce.dto.EcLogisticsDto;
import com.moyz.adi.ecommerce.dto.EcLogisticsTrackItem;
import com.moyz.adi.ecommerce.dto.EcOrderDto;
import com.moyz.adi.ecommerce.dto.EcProductDto;
import com.moyz.adi.ecommerce.dto.EcProductSearchReq;
import com.moyz.adi.ecommerce.dto.EcProductSkuDto;
import com.moyz.adi.ecommerce.enums.EcAfterSaleTypeEnum;
import com.moyz.adi.ecommerce.port.EcommerceActionPort;
import com.moyz.adi.ecommerce.port.EcommerceQueryPort;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.response.ChatResponse;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.JsonNode;

import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 4 层电商客服混合编排引擎集成单测：
 * 覆盖 L1 护栏/情绪/转人工、L2 FAQ 高置信快筛、L3 fast_model_id 路由、
 * 4 大核心场景（售前导购 / 售中查单物流 / 售后 LangGraph4j SOP + Vision 看图定损 / 政策 Hybrid RAG）及 L4 后置安全校验。
 */
class CsHybridOrchestratorTest {

    private static final String BOT_KB_UUID = "019b8500020070008000000000000001";

    private Map<String, String> redisStore;
    private EcommerceQueryPort queryPort;
    private EcommerceActionPort actionPort;
    private HybridSearchService hybridSearchService;
    private CsMessageMapper csMessageMapper;
    private CsSessionMapper csSessionMapper;
    private CsLongTermMemoryService csLongTermMemoryService;
    private CsModelResolver modelResolver;
    private CsVisionDamageAnalyzer visionDamageAnalyzer;

    private CsIntentRouterService intentRouterService;
    private CsHybridOrchestrator orchestrator;

    @BeforeAll
    static void initMyBatisTableInfo() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "cs-engine-test");
        TableInfoHelper.initTableInfo(assistant, CsMessage.class);
        TableInfoHelper.initTableInfo(assistant, CsSession.class);
    }

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setup() {
        redisStore = new ConcurrentHashMap<>();
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOps = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        when(valueOps.get(anyString())).thenAnswer(inv -> redisStore.get(inv.getArgument(0)));
        org.mockito.Mockito.doAnswer(inv -> {
            redisStore.put(inv.getArgument(0), inv.getArgument(1));
            return null;
        }).when(valueOps).set(anyString(), anyString(), any(Duration.class));

        queryPort = mock(EcommerceQueryPort.class);
        actionPort = mock(EcommerceActionPort.class);
        hybridSearchService = mock(HybridSearchService.class);
        csMessageMapper = mock(CsMessageMapper.class);
        csSessionMapper = mock(CsSessionMapper.class);
        when(csMessageMapper.selectList(any(Wrapper.class))).thenReturn(List.of());

        csLongTermMemoryService = mock(CsLongTermMemoryService.class);
        when(csLongTermMemoryService.loadMemorySnapshot(any(), any(), anyString()))
                .thenReturn(CsLongTermMemoryService.CsMemorySnapshot.builder()
                        .buyerSemanticFacts(List.of("偏好顺丰速运"))
                        .botInstructions(List.of("严禁私下承诺赔付"))
                        .promptBlock("[买家画像记忆]\n- 偏好顺丰速运\n\n[客服口径指令（必须严格遵守）]\n- 严禁私下承诺赔付")
                        .build());

        // Offline deterministic model resolver by default (overridden in fast_model_id test)
        modelResolver = new CsModelResolver() {
            @Override
            public Optional<AbstractLLMService> resolveFastModel(CsBot bot) {
                return Optional.empty();
            }

            @Override
            public Optional<AbstractLLMService> resolveChatModel(CsBot bot) {
                return Optional.empty();
            }

            @Override
            public Optional<AbstractLLMService> resolveVisionModel() {
                return Optional.empty();
            }
        };

        CsMessageService csMessageService = new CsMessageService();
        RedisChatMemoryStore memoryStore = mock(RedisChatMemoryStore.class);

        CsActionConfirmService confirmService = new CsActionConfirmService();
        ReflectionTestUtils.setField(confirmService, "stringRedisTemplate", redisTemplate);
        ReflectionTestUtils.setField(confirmService, "ecommerceQueryPort", queryPort);
        ReflectionTestUtils.setField(confirmService, "ecommerceActionPort", actionPort);
        ReflectionTestUtils.setField(confirmService, "csMessageMapper", csMessageMapper);
        ReflectionTestUtils.setField(confirmService, "csSessionMapper", csSessionMapper);
        ReflectionTestUtils.setField(confirmService, "csMessageService", csMessageService);
        ReflectionTestUtils.setField(confirmService, "redisChatMemoryStore", memoryStore);

        CsToolRegistry toolRegistry = new CsToolRegistry();
        CsEcommerceToolExecutor toolExecutor = new CsEcommerceToolExecutor();
        ReflectionTestUtils.setField(toolExecutor, "ecommerceQueryPort", queryPort);
        ReflectionTestUtils.setField(toolExecutor, "csActionConfirmService", confirmService);
        ReflectionTestUtils.setField(toolExecutor, "csToolRegistry", toolRegistry);

        CsGuardrailService guardrailService = new CsGuardrailService();
        CsFaqFastScreenService faqService = new CsFaqFastScreenService();
        ReflectionTestUtils.setField(faqService, "hybridSearchService", hybridSearchService);

        intentRouterService = new CsIntentRouterService();
        ReflectionTestUtils.setField(intentRouterService, "csModelResolver", modelResolver);

        PreSalePipeline preSalePipeline = new PreSalePipeline();
        ReflectionTestUtils.setField(preSalePipeline, "toolExecutor", toolExecutor);
        ReflectionTestUtils.setField(preSalePipeline, "hybridSearchService", hybridSearchService);
        ReflectionTestUtils.setField(preSalePipeline, "csModelResolver", modelResolver);

        InSalePipeline inSalePipeline = new InSalePipeline();
        ReflectionTestUtils.setField(inSalePipeline, "toolExecutor", toolExecutor);
        ReflectionTestUtils.setField(inSalePipeline, "csModelResolver", modelResolver);

        visionDamageAnalyzer = mock(CsVisionDamageAnalyzer.class);
        CsAfterSaleSopEngine sopEngine = new CsAfterSaleSopEngine();
        ReflectionTestUtils.setField(sopEngine, "toolExecutor", toolExecutor);
        ReflectionTestUtils.setField(sopEngine, "visionDamageAnalyzer", visionDamageAnalyzer);

        AfterSalePipeline afterSalePipeline = new AfterSalePipeline();
        ReflectionTestUtils.setField(afterSalePipeline, "afterSaleSopEngine", sopEngine);

        PolicyFaqPipeline policyFaqPipeline = new PolicyFaqPipeline();
        ReflectionTestUtils.setField(policyFaqPipeline, "hybridSearchService", hybridSearchService);
        ReflectionTestUtils.setField(policyFaqPipeline, "csModelResolver", modelResolver);

        CsPostCheckService postCheckService = new CsPostCheckService();
        ReflectionTestUtils.setField(postCheckService, "csMessageMapper", csMessageMapper);
        ReflectionTestUtils.setField(postCheckService, "csGuardrailService", guardrailService);

        orchestrator = new CsHybridOrchestrator();
        ReflectionTestUtils.setField(orchestrator, "csMessageService", csMessageService);
        ReflectionTestUtils.setField(orchestrator, "csMessageMapper", csMessageMapper);
        ReflectionTestUtils.setField(orchestrator, "csSessionMapper", csSessionMapper);
        ReflectionTestUtils.setField(orchestrator, "redisChatMemoryStore", memoryStore);
        ReflectionTestUtils.setField(orchestrator, "guardrailService", guardrailService);
        ReflectionTestUtils.setField(orchestrator, "faqFastScreenService", faqService);
        ReflectionTestUtils.setField(orchestrator, "intentRouterService", intentRouterService);
        ReflectionTestUtils.setField(orchestrator, "preSalePipeline", preSalePipeline);
        ReflectionTestUtils.setField(orchestrator, "inSalePipeline", inSalePipeline);
        ReflectionTestUtils.setField(orchestrator, "afterSalePipeline", afterSalePipeline);
        ReflectionTestUtils.setField(orchestrator, "policyFaqPipeline", policyFaqPipeline);
        ReflectionTestUtils.setField(orchestrator, "postCheckService", postCheckService);
        ReflectionTestUtils.setField(orchestrator, "csLongTermMemoryService", csLongTermMemoryService);
        ReflectionTestUtils.setField(orchestrator, "csModelResolver", modelResolver);
    }

    @Test
    void l1GuardrailBlocksSensitiveContentAndTriggersHandoffOnAngryOrExplicitRequest() {
        // 1) Sensitive word blocked
        CsSessionContext sensitiveCtx = buildCtx("BUYER_1001", "NORMAL", "请问这里支持刷单返现吗？", List.of());
        CsChatTurnResp blocked = orchestrator.orchestrateTurn(sensitiveCtx, dummyCustomerMsg(), System.currentTimeMillis());
        assertEquals("GUARDRAIL_BLOCKED", blocked.getIntentCategory());
        assertTrue(blocked.getReplyMessages().get(0).getContent().contains("敏感或违规内容"));

        // 2) Angry complaint triggers immediate QUEUING + SYSTEM_EVENT
        CsSessionContext angryCtx = buildCtx("BUYER_1004", "VIP", "你们简直是骗子垃圾商家，我要投诉到底！！", List.of());
        CsChatTurnResp handoff = orchestrator.orchestrateTurn(angryCtx, dummyCustomerMsg(), System.currentTimeMillis());
        assertEquals(CsSessionStatusEnum.QUEUING.getValue(), handoff.getSessionStatus());
        assertTrue(handoff.isHandoffSuggested());
        assertEquals("VIP", handoff.getSkillGroup());
        assertTrue(handoff.getSentimentScore() <= -0.65);
        assertTrue(handoff.getReplyMessages().stream()
                .anyMatch(m -> CsMessageTypeEnum.SYSTEM_EVENT.getValue().equals(m.getMsgType())
                        && "HANDOFF_TRIGGERED".equals(m.getPayload().path("eventType").asText())));
    }

    @Test
    void l2FaqFastScreenShortCircuitsHighConfidenceQuestionMatch() {
        when(hybridSearchService.searchFaqQuestionsByTrgm(anyString(), anyList(), anyInt(), anyDouble()))
                .thenReturn(List.of(KeywordSearchHit.builder()
                        .segmentUuid("019b8500022070008000000000000001")
                        .kbUuid(BOT_KB_UUID)
                        .docUuid("019b8500021070008000000000000001")
                        .matchedText("支持7天无理由退货吗？哪些商品不能退？")
                        .content("自物流签收次日起7日内支持7天无理由退换货，生鲜与拆封个护除外。")
                        .score(0.95)
                        .build()));

        CsSessionContext ctx = buildCtx("BUYER_1001", "NORMAL", "支持7天无理由退货吗？哪些商品不能退？", List.of());
        CsChatTurnResp resp = orchestrator.orchestrateTurn(ctx, dummyCustomerMsg(), System.currentTimeMillis());

        assertTrue(resp.isFaqFastHit());
        assertEquals("POLICY_FAQ", resp.getIntentCategory());
        assertFalse(resp.isHandoffSuggested());
        assertTrue(resp.getReplyMessages().get(0).getIsHitKb());
        assertTrue(resp.getReplyMessages().get(0).getContent().contains("7天无理由退换货"));
    }

    @Test
    void l3IntentRouterPrefersCsBotFastModelId() {
        AbstractLLMService mockFastService = mock(AbstractLLMService.class);
        AiModel fastAiModel = new AiModel();
        fastAiModel.setId(99L);
        fastAiModel.setName("qwen-turbo-fast");
        when(mockFastService.getAiModel()).thenReturn(fastAiModel);
        when(mockFastService.isEnabled()).thenReturn(true);

        ChatModel mockChatModel = mock(ChatModel.class);
        when(mockFastService.buildChatLLM(any())).thenReturn(mockChatModel);
        when(mockChatModel.chat(anyList())).thenReturn(ChatResponse.builder()
                .aiMessage(AiMessage.from("{\"intent\":\"PRE_SALE\",\"confidence\":0.97,\"reason\":\"商品导购\"}"))
                .build());

        CsModelResolver customResolver = new CsModelResolver() {
            @Override
            protected Optional<AbstractLLMService> findEnabledById(Long modelId) {
                return Long.valueOf(99L).equals(modelId) ? Optional.of(mockFastService) : Optional.empty();
            }
        };
        CsIntentRouterService router = new CsIntentRouterService();
        ReflectionTestUtils.setField(router, "csModelResolver", customResolver);

        CsSessionContext ctx = buildCtx("BUYER_1001", "NORMAL", "帮我选一款适合送礼的东西", List.of());
        ctx.getBot().setFastModelId(99L);
        ctx.getBot().setChatModelId(100L);

        IntentRouteResult route = router.route(ctx, null);
        assertEquals(CsIntentEnum.PRE_SALE, route.getIntent());
        assertTrue(route.isUsedFastModel());
        assertEquals("qwen-turbo-fast", route.getRouterModelName());
    }

    @Test
    void scenario1PreSaleShoppingGuideOutputsStructuredProductCard() {
        EcProductDto headphone = new EcProductDto();
        headphone.setUuid("019b8500050070008000000000000001");
        headphone.setSpuCode("SPU-DIG-001");
        headphone.setTitle("声阔 Space Pro 主动降噪头戴式蓝牙耳机");
        headphone.setBrand("SoundPro");
        headphone.setCategory("DIGITAL");
        headphone.setPrice(new BigDecimal("1299.00"));
        headphone.setStock(42);
        headphone.setStatus("ON_SALE");
        headphone.setSupport7dayReturn(true);
        headphone.setWarrantyMonths(12);
        headphone.setHighlights("48dB深度降噪、60小时续航");
        EcProductSkuDto sku = new EcProductSkuDto();
        sku.setUuid("019b8500051070008000000000000001");
        sku.setSkuCode("SKU-DIG-001-BLK");
        sku.setSkuName("曜石黑");
        sku.setPrice(new BigDecimal("1299.00"));
        sku.setStock(22);
        headphone.setSkus(List.of(sku));

        Page<EcProductDto> page = new Page<>(1, 4, 1);
        page.setRecords(List.of(headphone));
        when(queryPort.searchProducts(any(EcProductSearchReq.class), eq(1), anyInt())).thenReturn(page);
        when(hybridSearchService.search(anyString(), anyList(), eq(Set.of(KbBizCategoryEnum.PRODUCT, KbBizCategoryEnum.PROMOTION)), anyInt(), anyDouble()))
                .thenReturn(List.of());

        CsSessionContext ctx = buildCtx("BUYER_1001", "NORMAL", "推荐一款适合通勤的降噪耳机", List.of());
        CsChatTurnResp resp = orchestrator.orchestrateTurn(ctx, dummyCustomerMsg(), System.currentTimeMillis());

        assertEquals("PRE_SALE", resp.getIntentCategory());
        assertFalse(resp.isHandoffSuggested());
        CsMessageResp card = findCard(resp, CsMessageTypeEnum.CARD_PRODUCT);
        assertNotNull(card);
        assertEquals("1.0", card.getPayload().path("schemaVersion").asText());
        assertEquals("CARD_PRODUCT", card.getPayload().path("cardType").asText());
        assertEquals("SPU-DIG-001", card.getPayload().path("products").get(0).path("spuCode").asText());
        assertNoAutoIncrementIdInJson(card.getPayload());
    }

    @Test
    void scenario2InSaleLogisticsAndExceptionEscalationOutputLogisticsCard() {
        EcLogisticsDto exceptionLog = new EcLogisticsDto();
        exceptionLog.setUuid("019b8500065070008000000000000008");
        exceptionLog.setOrderUuid("019b8500060070008000000000000008");
        exceptionLog.setOrderNo("ORD202611280008");
        exceptionLog.setCarrierCode("YTO");
        exceptionLog.setCarrierName("圆通速递");
        exceptionLog.setTrackingNo("YT9988776655008");
        exceptionLog.setStatus("EXCEPTION");
        exceptionLog.setExceptionReason("杭州转运中心滞留超过48小时");
        EcLogisticsTrackItem track = new EcLogisticsTrackItem();
        track.setTime("2026-12-01 08:00:00");
        track.setLocation("杭州转运中心");
        track.setDescription("快件滞留异常，正在核查");
        exceptionLog.setTracks(List.of(track));

        when(queryPort.getBuyerLogistics("BUYER_1003", "ORD202611280008")).thenReturn(exceptionLog);

        CsSessionContext ctx = buildCtx("BUYER_1003", "GOLD", "帮我查一下订单 ORD202611280008 的物流快递怎么滞留了", List.of());
        CsChatTurnResp resp = orchestrator.orchestrateTurn(ctx, dummyCustomerMsg(), System.currentTimeMillis());

        assertEquals("IN_SALE", resp.getIntentCategory());
        assertTrue(resp.isHandoffSuggested());
        assertTrue(resp.isSuggestTicket());
        assertEquals("LOGISTICS_EXCEPTION", resp.getHandoffReason());

        CsMessageResp card = findCard(resp, CsMessageTypeEnum.CARD_LOGISTICS);
        assertNotNull(card);
        assertTrue(card.getPayload().path("isException").asBoolean());
        assertEquals("YT9988776655008", card.getPayload().path("trackingNo").asText());
        assertNoAutoIncrementIdInJson(card.getPayload());
    }

    @Test
    void scenario3AfterSaleSopWithVisionDamageInspectAndHighValueEscalation() {
        EcOrderDto vipOrder = new EcOrderDto();
        vipOrder.setUuid("019b8500060070008000000000000011");
        vipOrder.setOrderNo("ORD202612020011");
        vipOrder.setBuyerId("BUYER_1004");
        vipOrder.setStatus("DELIVERED");
        vipOrder.setPayAmount(new BigDecimal("1299.00"));
        when(queryPort.getBuyerOrderDetail("BUYER_1004", "ORD202612020011")).thenReturn(vipOrder);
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

        when(visionDamageAnalyzer.analyze(anyString(), eq(List.of("https://cdn.example.com/damaged-headphone.jpg"))))
                .thenReturn(VisionDamageResult.builder()
                        .analyzed(true)
                        .visionModelUsed(true)
                        .visionModelName("qwen2-vl-7b-instruct")
                        .damageDetected(true)
                        .issueType("DAMAGED_PRODUCT")
                        .severity("HIGH")
                        .summary("照片显示耳机右侧耳罩支架断裂且外包装明显压损")
                        .recommendedAction("RETURN_REFUND")
                        .build());

        CsSessionContext ctx = buildCtx("BUYER_1004", "VIP",
                "订单 ORD202612020011 收到的降噪耳机破损了，这是实拍图，我要退货退款",
                List.of("https://cdn.example.com/damaged-headphone.jpg"));
        CsChatTurnResp resp = orchestrator.orchestrateTurn(ctx, dummyCustomerMsg(), System.currentTimeMillis());

        assertEquals("AFTER_SALE", resp.getIntentCategory());
        assertTrue(resp.isHandoffSuggested());
        assertTrue(resp.isSuggestTicket());
        assertEquals("HIGH_RISK_AFTER_SALE", resp.getHandoffReason());
        verify(visionDamageAnalyzer).analyze(anyString(), eq(List.of("https://cdn.example.com/damaged-headphone.jpg")));

        CsMessageResp confirmCard = findCard(resp, CsMessageTypeEnum.CARD_ACTION_CONFIRM);
        assertNotNull(confirmCard);
        assertEquals("CREATE_AFTER_SALE", confirmCard.getPayload().path("actionType").asText());
        assertEquals("HIGH", confirmCard.getPayload().path("riskLevel").asText());
        assertTrue(confirmCard.getPayload().path("requiresHumanReview").asBoolean());
        assertTrue(confirmCard.getPayload().path("suggestHandoff").asBoolean());
        assertTrue(confirmCard.getPayload().path("suggestTicket").asBoolean());
        assertEquals("/cs/api/actions/confirm", confirmCard.getPayload().path("confirmEndpoint").asText());
        assertTrue(confirmCard.getPayload().path("params").path("visionAssessment").asText().contains("耳罩支架断裂"));
        assertNoAutoIncrementIdInJson(confirmCard.getPayload());

        CsMessageResp sysEvent = findCard(resp, CsMessageTypeEnum.SYSTEM_EVENT);
        assertNotNull(sysEvent);
        assertEquals("HANDOFF_SUGGESTED", sysEvent.getPayload().path("eventType").asText());
        assertNoAutoIncrementIdInJson(sysEvent.getPayload());
    }

    @Test
    void scenario4PolicyHybridRagAndL4LowConfidenceAndConsecutiveDislikeCheck() {
        // 1) Policy Hybrid RAG hit (filtered to POLICY/FAQ)
        when(hybridSearchService.searchFaqQuestionsByTrgm(anyString(), anyList(), anyInt(), anyDouble())).thenReturn(List.of());
        when(hybridSearchService.search(anyString(), anyList(), eq(Set.of(KbBizCategoryEnum.POLICY, KbBizCategoryEnum.FAQ)), anyInt(), anyDouble()))
                .thenReturn(List.of(HybridSearchResult.builder()
                        .segmentUuid("019b8500022070008000000000000007")
                        .kbUuid(BOT_KB_UUID)
                        .docUuid("019b8500021070008000000000000001")
                        .matchedQuestion("怎么开发票？支持企业增值税专票吗？")
                        .content("商城支持开具电子普通发票和增值税专用发票，1-3个工作日推送至邮箱。")
                        .retrievalSource("HYBRID")
                        .confidenceScore(0.84)
                        .build()));

        CsSessionContext policyCtx = buildCtx("BUYER_1001", "NORMAL", "企业采购能开增值税专用发票吗？", List.of());
        CsChatTurnResp policyResp = orchestrator.orchestrateTurn(policyCtx, dummyCustomerMsg(), System.currentTimeMillis());

        assertEquals("POLICY_FAQ", policyResp.getIntentCategory());
        assertFalse(policyResp.isHandoffSuggested());
        assertTrue(policyResp.getReplyMessages().get(0).getIsHitKb());
        assertTrue(policyResp.getReplyMessages().get(0).getContent().contains("增值税专用发票"));
        assertEquals(1, policyResp.getReplyMessages().get(0).getRefSources().size());

        // 2) Consecutive dislikes >= 2 triggers L4 handoff even on a high-confidence reply
        CsMessage dislike1 = new CsMessage();
        dislike1.setSenderType(CsSenderTypeEnum.AI.getValue());
        dislike1.setFeedback(CsMessageFeedbackEnum.DISLIKE.getValue());
        CsMessage dislike2 = new CsMessage();
        dislike2.setSenderType(CsSenderTypeEnum.AI.getValue());
        dislike2.setFeedback(CsMessageFeedbackEnum.DISLIKE.getValue());
        when(csMessageMapper.selectList(any(Wrapper.class))).thenReturn(List.of(dislike1, dislike2));

        CsChatTurnResp dislikeResp = orchestrator.orchestrateTurn(policyCtx, dummyCustomerMsg(), System.currentTimeMillis());
        assertTrue(dislikeResp.isHandoffSuggested());
        assertEquals("CONSECUTIVE_DISLIKES", dislikeResp.getHandoffReason());
    }

    @Test
    void inSaleCancelAndAddressChangeEmitConfirmCardsAndL4ScrubsForbiddenPromises() {
        // 1) Cancel pending order -> CARD_ACTION_CONFIRM(CANCEL_ORDER)
        EcOrderDto pending = new EcOrderDto();
        pending.setUuid("019b8500060070008000000000000001");
        pending.setOrderNo("ORD202612040001");
        pending.setBuyerId("BUYER_1001");
        pending.setStatus("PENDING_PAY");
        pending.setPayAmount(new BigDecimal("249.00"));
        pending.setReceiverName("林晓萌");
        pending.setReceiverPhone("138****1001");
        pending.setShippingAddress("上海市浦东新区原地址");
        when(queryPort.getBuyerOrderDetail("BUYER_1001", "ORD202612040001")).thenReturn(pending);

        CsSessionContext cancelCtx = buildCtx("BUYER_1001", "NORMAL", "帮我取消订单 ORD202612040001", List.of());
        CsChatTurnResp cancelResp = orchestrator.orchestrateTurn(cancelCtx, dummyCustomerMsg(), System.currentTimeMillis());
        assertEquals("IN_SALE", cancelResp.getIntentCategory());
        CsMessageResp cancelCard = findCard(cancelResp, CsMessageTypeEnum.CARD_ACTION_CONFIRM);
        assertNotNull(cancelCard);
        assertEquals("CANCEL_ORDER", cancelCard.getPayload().path("actionType").asText());
        assertNoAutoIncrementIdInJson(cancelCard.getPayload());

        // 2) Address change -> CARD_ACTION_CONFIRM(UPDATE_ADDRESS)
        CsSessionContext addrCtx = buildCtx("BUYER_1001", "NORMAL",
                "帮我把订单 ORD202612040001 收货地址改为上海市徐汇区漕河泾开发区88号", List.of());
        CsChatTurnResp addrResp = orchestrator.orchestrateTurn(addrCtx, dummyCustomerMsg(), System.currentTimeMillis());
        CsMessageResp addrCard = findCard(addrResp, CsMessageTypeEnum.CARD_ACTION_CONFIRM);
        assertNotNull(addrCard);
        assertEquals("UPDATE_ADDRESS", addrCard.getPayload().path("actionType").asText());
        assertEquals("上海市徐汇区漕河泾开发区88号", addrCard.getPayload().path("params").path("shippingAddress").asText());
        assertNoAutoIncrementIdInJson(addrCard.getPayload());

        // 3) Over 7-day dispute after-sale -> HIGH risk confirm card + handoff & ticket flags
        EcOrderDto oldOrder = new EcOrderDto();
        oldOrder.setUuid("019b8500060070008000000000000006");
        oldOrder.setOrderNo("ORD202611180006");
        oldOrder.setBuyerId("BUYER_1002");
        oldOrder.setStatus("DELIVERED");
        oldOrder.setPayAmount(new BigDecimal("229.00"));
        when(queryPort.getBuyerOrderDetail("BUYER_1002", "ORD202611180006")).thenReturn(oldOrder);
        when(queryPort.checkAfterSaleEligibility("BUYER_1002", "ORD202611180006", EcAfterSaleTypeEnum.RETURN_REFUND, null))
                .thenReturn(AfterSaleEligibilityResult.builder()
                        .orderNo("ORD202611180006")
                        .orderStatus("DELIVERED")
                        .eligible(true)
                        .within7Days(false)
                        .support7DayReturn(true)
                        .highValueOrder(false)
                        .requiresHumanReview(true)
                        .maxRefundAmount(new BigDecimal("229.00"))
                        .reasons(List.of("订单签收已超过7天（已签收 12 天），超出自助无理由退换期，需转人工核实"))
                        .build());

        CsSessionContext over7Ctx = buildCtx("BUYER_1002", "SILVER", "我要申请退货 ORD202611180006", List.of());
        CsChatTurnResp over7Resp = orchestrator.orchestrateTurn(over7Ctx, dummyCustomerMsg(), System.currentTimeMillis());
        assertEquals("AFTER_SALE", over7Resp.getIntentCategory());
        assertTrue(over7Resp.isHandoffSuggested());
        assertTrue(over7Resp.isSuggestTicket());
        CsMessageResp over7Card = findCard(over7Resp, CsMessageTypeEnum.CARD_ACTION_CONFIRM);
        assertNotNull(over7Card);
        assertEquals("HIGH", over7Card.getPayload().path("riskLevel").asText());
        assertTrue(over7Card.getPayload().path("requiresHumanReview").asBoolean());

        // 4) L4 forbidden promise scrubbing
        CsPostCheckService postCheck = new CsPostCheckService();
        ReflectionTestUtils.setField(postCheck, "csMessageMapper", csMessageMapper);
        ReflectionTestUtils.setField(postCheck, "csGuardrailService", new CsGuardrailService());
        var checked = postCheck.evaluate(cancelCtx, "放心，我们为您提供无条件全额赔付，也可私下转账", 0.90, false, false, "");
        assertFalse(checked.getSanitizedReply().contains("无条件全额赔付"));
        assertFalse(checked.getSanitizedReply().contains("私下转账"));
    }

    @Test
    void phase2ExternalDtosNeverExposeAutoIncrementIds() {
        for (Class<?> clazz : List.of(CsChatTurnResp.class, CsActionConfirmResp.class)) {
            for (Field f : clazz.getDeclaredFields()) {
                assertFalse("id".equals(f.getName()), clazz.getSimpleName() + " must not expose id");
                assertFalse(f.getName().endsWith("Id"), clazz.getSimpleName() + " must not expose DB FK: " + f.getName());
            }
        }
    }

    private CsSessionContext buildCtx(String buyerId, String vipLevel, String message, List<String> images) {
        CsSession session = new CsSession();
        session.setId(801L);
        session.setUuid("019b8500070070008000000000000801");
        session.setBotId(1L);
        session.setBotUuid("019b8500030070008000000000000001");
        session.setCustomerId(1001L);
        session.setCustomerUuid("019b8500040070008000000000000001");
        session.setStatus(CsSessionStatusEnum.AI_SERVING.getValue());

        CsBot bot = new CsBot();
        bot.setId(1L);
        bot.setUuid("019b8500030070008000000000000001");
        bot.setName("小智电商客服");
        bot.setKbUuids(JsonUtil.toJsonNode("[\"" + BOT_KB_UUID + "\"]"));
        bot.setQuickQuestions(JsonUtil.toJsonNode("[\"运费怎么算？\", \"怎么开发票？\"]"));
        bot.setHandoffPolicy(JsonUtil.toJsonNode(
                "{\"low_score_threshold\":0.55,\"max_consecutive_dislikes\":2,\"enable_sentiment_handoff\":true,\"high_value_refund_threshold\":500}"));
        bot.setGuardrailConfig(JsonUtil.toJsonNode(
                "{\"enable_sensitive_filter\":true,\"strict_policy_grounding\":true,\"forbidden_promises\":[\"无条件全额赔付\",\"私下转账\"]}"));

        CsVisitorPrincipal visitor = CsVisitorPrincipal.builder()
                .customerId(1001L)
                .customerUuid("019b8500040070008000000000000001")
                .externalBuyerId(buyerId)
                .vipLevel(vipLevel)
                .build();

        return CsSessionContext.builder()
                .session(session)
                .bot(bot)
                .visitor(visitor)
                .userMessage(message)
                .imageUrls(images)
                .build();
    }

    private CsMessageResp dummyCustomerMsg() {
        CsMessageResp m = new CsMessageResp();
        m.setUuid("019b8500075070008000000000000001");
        m.setSenderType(CsSenderTypeEnum.CUSTOMER.getValue());
        return m;
    }

    private CsMessageResp findCard(CsChatTurnResp resp, CsMessageTypeEnum type) {
        return resp.getReplyMessages().stream()
                .filter(m -> type.getValue().equals(m.getMsgType()))
                .findFirst()
                .orElse(null);
    }

    private void assertNoAutoIncrementIdInJson(JsonNode node) {
        if (node == null || node.isNull()) {
            return;
        }
        if (node.isObject()) {
            Iterator<Map.Entry<String, JsonNode>> fields = node.properties().iterator();
            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> entry = fields.next();
                String key = entry.getKey();
                assertFalse("id".equals(key) || "customerId".equals(key) || "sessionId".equals(key)
                                || "orderId".equals(key) || "productId".equals(key) || "skuId".equals(key),
                        "Card payload must never expose internal DB id field: " + key);
                assertNoAutoIncrementIdInJson(entry.getValue());
            }
        } else if (node.isArray()) {
            for (JsonNode child : node) {
                assertNoAutoIncrementIdInJson(child);
            }
        }
    }
}
