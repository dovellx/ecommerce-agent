package com.moyz.adi.cs.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.moyz.adi.common.entity.AiModel;
import com.moyz.adi.common.entity.KnowledgeBase;
import com.moyz.adi.common.entity.Workflow;
import com.moyz.adi.common.exception.BaseException;
import com.moyz.adi.common.service.AiModelService;
import com.moyz.adi.common.service.CharacterMemoryInstructionService;
import com.moyz.adi.common.service.KnowledgeBaseService;
import com.moyz.adi.common.service.WorkflowService;
import com.moyz.adi.common.util.JsonUtil;
import com.moyz.adi.common.util.SpringUtil;
import com.moyz.adi.cs.dto.CsBotAdminResp;
import com.moyz.adi.cs.dto.CsBotSaveReq;
import com.moyz.adi.cs.dto.CsGuardrailConfigDto;
import com.moyz.adi.cs.dto.CsHandoffPolicyDto;
import com.moyz.adi.cs.entity.CsBot;
import com.moyz.adi.cs.mapper.CsBotMapper;
import com.moyz.adi.cs.tool.CsToolRegistry;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationContext;
import org.springframework.context.MessageSource;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class CsBotServiceTest {

    private CsBotService csBotService;
    private CsBotMapper csBotMapper;
    private AiModelService aiModelService;
    private KnowledgeBaseService knowledgeBaseService;
    private WorkflowService workflowService;
    private CharacterMemoryInstructionService instructionService;
    private CsToolRegistry csToolRegistry;

    @BeforeEach
    void setUp() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), "csBotFixture"), CsBot.class);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), "kbFixture"), KnowledgeBase.class);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), "wfFixture"), Workflow.class);

        ApplicationContext ctx = mock(ApplicationContext.class);
        MessageSource messageSource = mock(MessageSource.class);
        when(ctx.getBean(MessageSource.class)).thenReturn(messageSource);
        when(messageSource.getMessage(any(String.class), any(), any())).thenAnswer(inv -> inv.getArgument(0));
        ReflectionTestUtils.setField(SpringUtil.class, "applicationContext", ctx);

        csBotService = new CsBotService();
        csBotMapper = mock(CsBotMapper.class);
        aiModelService = mock(AiModelService.class);
        knowledgeBaseService = mock(KnowledgeBaseService.class);
        workflowService = mock(WorkflowService.class);
        instructionService = mock(CharacterMemoryInstructionService.class);
        csToolRegistry = new CsToolRegistry();

        ReflectionTestUtils.setField(csBotService, "baseMapper", csBotMapper);
        ReflectionTestUtils.setField(csBotService, "entityClass", CsBot.class);
        ReflectionTestUtils.setField(csBotService, "mapperClass", CsBotMapper.class);
        ReflectionTestUtils.setField(csBotService, "aiModelService", aiModelService);
        ReflectionTestUtils.setField(csBotService, "knowledgeBaseService", knowledgeBaseService);
        ReflectionTestUtils.setField(csBotService, "workflowService", workflowService);
        ReflectionTestUtils.setField(csBotService, "characterMemoryInstructionService", instructionService);
        ReflectionTestUtils.setField(csBotService, "csToolRegistry", csToolRegistry);
    }

    @AfterEach
    void tearDown() {
        ReflectionTestUtils.setField(SpringUtil.class, "applicationContext", null);
    }

    @Test
    void toAdminRespParsesSnakeCasePoliciesAndNeverExposesInternalId() {
        CsBot bot = new CsBot();
        bot.setId(99L);
        bot.setUuid("019b8500030070008000000000000001");
        bot.setName("小智电商客服");
        bot.setChatModelId(12L);
        bot.setFastModelId(15L);
        bot.setAfterSaleWorkflowUuid("019b8500080070008000000000000001");
        bot.setHandoffPolicy(JsonUtil.toJsonNode("""
                {"low_score_threshold":0.6,"faq_fast_threshold":0.9,"max_consecutive_dislikes":3,
                 "enable_sentiment_handoff":false,"high_value_refund_threshold":800,
                 "explicit_keywords":["转人工","投诉"]}
                """));
        bot.setGuardrailConfig(JsonUtil.toJsonNode("""
                {"enable_sensitive_filter":true,"strict_policy_grounding":true,
                 "sensitive_words":["违禁词A"],"forbidden_promises":["私下转账"]}
                """));
        bot.setIsDefault(true);
        bot.setIsEnable(true);

        AiModel chatModel = new AiModel();
        chatModel.setId(12L);
        chatModel.setName("gpt-4o");
        chatModel.setTitle("GPT-4o");
        AiModel fastModel = new AiModel();
        fastModel.setId(15L);
        fastModel.setName("gpt-4o-mini");
        fastModel.setTitle("GPT-4o Mini");
        Workflow wf = new Workflow();
        wf.setUuid("019b8500080070008000000000000001");
        wf.setTitle("电商售后标准SOP工作流");
        when(instructionService.countAliveByScope(any())).thenReturn(3L);

        CsBotAdminResp resp = csBotService.toAdminResp(
                bot,
                Map.of(12L, chatModel, 15L, fastModel),
                Map.of(wf.getUuid(), wf)
        );

        assertEquals("019b8500030070008000000000000001", resp.getUuid());
        assertEquals("GPT-4o", resp.getChatModelTitle());
        assertEquals("GPT-4o Mini", resp.getFastModelTitle());
        assertEquals("电商售后标准SOP工作流", resp.getAfterSaleWorkflowTitle());
        assertEquals(3L, resp.getInstructionCount());
        assertEquals(0.6, resp.getHandoffPolicy().getLowScoreThreshold());
        assertEquals(0.9, resp.getHandoffPolicy().getFaqFastThreshold());
        assertEquals(3, resp.getHandoffPolicy().getMaxConsecutiveDislikes());
        assertFalse(resp.getHandoffPolicy().getEnableSentimentHandoff());
        assertEquals(0, new BigDecimal("800").compareTo(resp.getHandoffPolicy().getHighValueRefundThreshold()));
        assertEquals(List.of("转人工", "投诉"), resp.getHandoffPolicy().getExplicitKeywords());
        assertEquals(List.of("违禁词A"), resp.getGuardrailConfig().getSensitiveWords());
        assertEquals(List.of("私下转账"), resp.getGuardrailConfig().getForbiddenPromises());

        JsonNode serialized = JsonUtil.toJsonNode(JsonUtil.toJson(resp));
        assertFalse(serialized.has("id"), "CsBotAdminResp must never expose database auto-increment id");
    }

    @Test
    void saveOrUpdateBotRejectsUnknownToolCode() {
        CsBotSaveReq req = new CsBotSaveReq();
        req.setName("测试机器人");
        req.setToolCodes(List.of("search_products", "nonexistent_tool"));

        BaseException ex = assertThrows(BaseException.class, () -> csBotService.saveOrUpdateBot(req));
        assertTrue(ex.getInfo().contains("nonexistent_tool"));
    }

    @Test
    void saveOrUpdateBotWritesSnakeCaseJsonbAndPreservesUnknownKeys() {
        CsBot existing = new CsBot();
        existing.setId(5L);
        existing.setUuid("019b8500030070008000000000000001");
        existing.setName("旧名称");
        existing.setIsDefault(true);
        existing.setIsEnable(true);
        ObjectNode existingHandoff = JsonUtil.getObjectMapper().createObjectNode();
        existingHandoff.put("custom_future_flag", "keep_me");
        existing.setHandoffPolicy(existingHandoff);

        Workflow wf = new Workflow();
        wf.setUuid("019b8500080070008000000000000001");
        wf.setTitle("售后SOP");
        when(workflowService.getByUuid(wf.getUuid())).thenReturn(wf);

        when(csBotMapper.selectOne(any(), anyBoolean())).thenReturn(existing);
        when(csBotMapper.updateById(any(CsBot.class))).thenReturn(1);
        when(csBotMapper.update(any(), any())).thenReturn(0);
        when(instructionService.countAliveByScope(any())).thenReturn(0L);
        // Set workflowService & knowledgeBaseService null for lightweight query avoids lambdaQuery chain NPE on mock
        ReflectionTestUtils.setField(csBotService, "knowledgeBaseService", null);
        ReflectionTestUtils.setField(csBotService, "aiModelService", null);

        CsBotSaveReq req = new CsBotSaveReq();
        req.setUuid(existing.getUuid());
        req.setName("升级版智能客服");
        req.setToolCodes(List.of("search_products", "prepare_after_sale"));
        req.setAfterSaleWorkflowUuid(wf.getUuid());
        req.setIsEnable(true);
        req.setIsDefault(true);

        CsHandoffPolicyDto handoff = new CsHandoffPolicyDto();
        handoff.setLowScoreThreshold(0.62);
        handoff.setFaqFastThreshold(0.91);
        handoff.setMaxConsecutiveDislikes(3);
        handoff.setEnableSentimentHandoff(true);
        handoff.setHighValueRefundThreshold(new BigDecimal("600"));
        handoff.setExplicitKeywords(List.of("转人工", "找经理"));
        req.setHandoffPolicy(handoff);

        CsGuardrailConfigDto guardrail = new CsGuardrailConfigDto();
        guardrail.setEnableSensitiveFilter(true);
        guardrail.setStrictPolicyGrounding(true);
        guardrail.setSensitiveWords(List.of("刷单", "外挂"));
        guardrail.setForbiddenPromises(List.of("无条件免单"));
        req.setGuardrailConfig(guardrail);

        CsBotService spyService = spy(csBotService);
        doReturn(existing).when(spyService).findByUuid(existing.getUuid());
        doReturn(true).when(spyService).updateById(any(CsBot.class));
        doReturn(new CsBotAdminResp()).when(spyService).getAdminBotByUuid(existing.getUuid());
        doNothing().when(spyService).clearOtherDefaultBots(any());
        spyService.saveOrUpdateBot(req);

        ArgumentCaptor<CsBot> captor = ArgumentCaptor.forClass(CsBot.class);
        verify(spyService).updateById(captor.capture());
        CsBot saved = captor.getValue();
        assertEquals("升级版智能客服", saved.getName());
        assertEquals("keep_me", saved.getHandoffPolicy().get("custom_future_flag").asText());
        assertEquals(0.62, saved.getHandoffPolicy().get("low_score_threshold").asDouble());
        assertEquals(0.91, saved.getHandoffPolicy().get("faq_fast_threshold").asDouble());
        assertEquals(3, saved.getHandoffPolicy().get("max_consecutive_dislikes").asInt());
        assertEquals(600, saved.getHandoffPolicy().get("high_value_refund_threshold").asInt());
        assertEquals("刷单", saved.getGuardrailConfig().get("sensitive_words").get(0).asText());
        assertEquals("无条件免单", saved.getGuardrailConfig().get("forbidden_promises").get(0).asText());
    }

    @Test
    void softDeleteRejectsDefaultBot() {
        CsBot defaultBot = new CsBot();
        defaultBot.setId(1L);
        defaultBot.setUuid("bot-default");
        defaultBot.setIsDefault(true);
        CsBotService spyService = spy(csBotService);
        doReturn(defaultBot).when(spyService).findByUuid("bot-default");

        assertThrows(BaseException.class, () -> spyService.softDeleteBot("bot-default"));
    }
}
