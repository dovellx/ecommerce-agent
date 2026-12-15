package com.moyz.adi.cs.memory;

import com.moyz.adi.common.entity.CharacterMemoryEpisodic;
import com.moyz.adi.common.entity.CharacterMemoryInstruction;
import com.moyz.adi.common.entity.CharacterMemorySemantic;
import com.moyz.adi.common.languagemodel.AbstractLLMService;
import com.moyz.adi.common.memory.longterm.EpisodicMemoryService;
import com.moyz.adi.common.memory.longterm.InstructionMemoryService;
import com.moyz.adi.common.memory.longterm.LongTermMemoryService;
import com.moyz.adi.common.memory.longterm.SemanticMemoryService;
import com.moyz.adi.common.memory.vo.ExtractedEpisodicEvent;
import com.moyz.adi.common.memory.vo.MemoryAddParam;
import com.moyz.adi.common.memory.vo.MemoryScope;
import com.moyz.adi.common.service.CharacterMemoryEpisodicService;
import com.moyz.adi.common.service.CharacterMemoryInstructionService;
import com.moyz.adi.common.service.CharacterMemorySemanticService;
import com.moyz.adi.cs.config.CsMemoryExtractProperties;
import com.moyz.adi.cs.engine.CsSessionContext;
import com.moyz.adi.cs.memory.kafka.BuyerMemoryExtractProducer;
import jakarta.annotation.Resource;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 电商智能客服长期记忆门面：彻底解耦 {@code characterId}，拆分为：
 * <ul>
 *   <li><strong>买家画像记忆（按 {@code CUSTOMER:customerId} 隔离）</strong>：语义事实（偏好/VIP属性/常用诉求）+ 情景事件（历史退换/投诉轨迹）；</li>
 *   <li><strong>客服口径指令（按 {@code BOT:botId} 隔离）</strong>：全局生效的话术红线与服务规范，全量注入系统提示词。</li>
 * </ul>
 */
@Slf4j
@Service
public class CsLongTermMemoryService {

    @Resource
    private SemanticMemoryService semanticMemoryService;

    @Resource
    private EpisodicMemoryService episodicMemoryService;

    @Resource
    private InstructionMemoryService instructionMemoryService;

    @Resource
    private LongTermMemoryService longTermMemoryService;

    @Resource
    private CharacterMemorySemanticService characterMemorySemanticService;

    @Resource
    private CharacterMemoryEpisodicService characterMemoryEpisodicService;

    @Resource
    private CharacterMemoryInstructionService characterMemoryInstructionService;

    @Resource
    private CsMemoryExtractProperties memoryExtractProperties;

    @Resource
    private ObjectProvider<BuyerMemoryExtractProducer> buyerMemoryExtractProducer;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class CsMemorySnapshot {
        @Builder.Default
        private List<String> buyerSemanticFacts = new ArrayList<>();
        @Builder.Default
        private List<String> buyerEpisodicEvents = new ArrayList<>();
        @Builder.Default
        private List<String> botInstructions = new ArrayList<>();
        private String promptBlock;
    }

    /**
     * 综合召回「买家画像记忆（customerId）」+「客服口径指令（botId）」。
     */
    public CsMemorySnapshot loadMemorySnapshot(Long customerId, Long botId, String queryText) {
        Set<String> buyerFacts = new LinkedHashSet<>();
        Set<String> buyerEvents = new LinkedHashSet<>();
        List<String> botInstructions = new ArrayList<>();

        if (customerId != null && customerId > 0) {
            MemoryScope customerScope = MemoryScope.ofCustomer(customerId);
            // 1) 向量召回语义画像（不可用时安全降级）
            if (StringUtils.isNotBlank(queryText)) {
                try {
                    buyerFacts.addAll(semanticMemoryService.searchRelevantTexts(customerScope, queryText, 3, 0.55));
                } catch (Exception e) {
                    log.debug("Semantic vector recall skipped for customer {}: {}", customerId, e.getMessage());
                }
            }
            // 2) 关系表兜底/补充最新画像事实
            try {
                List<CharacterMemorySemantic> relFacts = characterMemorySemanticService.listAliveByScope(customerScope, 5);
                if (relFacts != null) {
                    for (CharacterMemorySemantic row : relFacts) {
                        if (StringUtils.isNotBlank(row.getContent())) {
                            buyerFacts.add(row.getContent().trim());
                        }
                    }
                }
            } catch (Exception e) {
                log.debug("Relational semantic memory load skipped for customer {}: {}", customerId, e.getMessage());
            }

            // 3) 情景事件（向量召回 + 时间轴近期事件）
            if (StringUtils.isNotBlank(queryText)) {
                try {
                    List<CharacterMemoryEpisodic> vecEvents = episodicMemoryService.searchRelevantEvents(customerScope, queryText, 3, 0.55);
                    for (CharacterMemoryEpisodic ev : vecEvents) {
                        buyerEvents.add(formatEpisodic(ev));
                    }
                } catch (Exception e) {
                    log.debug("Episodic vector recall skipped for customer {}: {}", customerId, e.getMessage());
                }
            }
            try {
                List<CharacterMemoryEpisodic> recent = characterMemoryEpisodicService.listRecentByScope(customerScope, 3);
                if (recent != null) {
                    for (CharacterMemoryEpisodic ev : recent) {
                        if (StringUtils.isNotBlank(ev.getContent())) {
                            buyerEvents.add(formatEpisodic(ev));
                        }
                    }
                }
            } catch (Exception e) {
                log.debug("Relational episodic memory load skipped for customer {}: {}", customerId, e.getMessage());
            }
        }

        if (botId != null && botId > 0) {
            try {
                List<CharacterMemoryInstruction> rules = characterMemoryInstructionService.listForInjection(MemoryScope.ofBot(botId));
                if (rules != null) {
                    for (CharacterMemoryInstruction rule : rules) {
                        if (StringUtils.isNotBlank(rule.getContent())) {
                            botInstructions.add(rule.getContent().trim());
                        }
                    }
                }
            } catch (Exception e) {
                log.debug("Bot instruction memory load skipped for bot {}: {}", botId, e.getMessage());
            }
        }

        String promptBlock = formatPromptBlock(new ArrayList<>(buyerFacts), new ArrayList<>(buyerEvents), botInstructions);
        return CsMemorySnapshot.builder()
                .buyerSemanticFacts(new ArrayList<>(buyerFacts))
                .buyerEpisodicEvents(new ArrayList<>(buyerEvents))
                .botInstructions(botInstructions)
                .promptBlock(promptBlock)
                .build();
    }

    /**
     * 写入一条买家画像语义事实（严格按 {@code CUSTOMER:customerId} 隔离，不关联 characterId）。
     */
    public CharacterMemorySemantic saveBuyerProfileFact(Long customerId, String factText) {
        if (customerId == null || customerId <= 0 || StringUtils.isBlank(factText)) {
            return null;
        }
        return semanticMemoryService.addFact(MemoryScope.ofCustomer(customerId), -1L, factText);
    }

    /**
     * 追加买家情景事件（如售后申请、投诉升级等，严格按 {@code CUSTOMER:customerId} 隔离）。
     */
    public void recordBuyerEpisodicEvent(Long customerId, Long sourceMsgId, String summary, String eventType, int importance) {
        if (customerId == null || customerId <= 0 || StringUtils.isBlank(summary)) {
            return;
        }
        ExtractedEpisodicEvent ev = new ExtractedEpisodicEvent();
        ev.setSummary(summary.trim());
        ev.setEventType(StringUtils.defaultIfBlank(eventType, "GENERAL"));
        ev.setImportance(importance);
        episodicMemoryService.batchAdd(MemoryScope.ofCustomer(customerId), -1L, sourceMsgId, List.of(ev), true);
    }

    /**
     * 写入一条客服机器人全局口径指令（严格按 {@code BOT:botId} 隔离，不关联 characterId）。
     */
    public CharacterMemoryInstruction saveBotInstruction(Long botId, Long operatorUserId, String ruleText) {
        if (botId == null || botId <= 0 || StringUtils.isBlank(ruleText)) {
            return null;
        }
        return instructionMemoryService.addInstructionRule(MemoryScope.ofBot(botId), operatorUserId, -1L, ruleText);
    }

    /**
     * 更新指定客服机器人的某条口径指令（强制校验 BOT:botId 作用域归属）。
     */
    public CharacterMemoryInstruction updateBotInstruction(Long botId, String instructionUuid, Long operatorUserId, String ruleText) {
        return characterMemoryInstructionService.updateContentByScope(
                instructionUuid, MemoryScope.ofBot(botId), ruleText, operatorUserId);
    }

    /**
     * 删除指定客服机器人的某条口径指令（强制校验 BOT:botId 作用域归属）。
     */
    public boolean deleteBotInstruction(Long botId, String instructionUuid) {
        return characterMemoryInstructionService.softDeleteByScope(instructionUuid, MemoryScope.ofBot(botId));
    }

    /**
     * 会话轮次结束后异步提取买家长期画像记忆（跳过指令提取，防止买家输入污染机器人全局口径）。
     */
    public void extractBuyerMemoryAsync(CsSessionContext ctx, String assistantReply, AbstractLLMService fastLlmService) {
        if (ctx == null || ctx.getCustomerId() == null || ctx.getCustomerId() <= 0
                || fastLlmService == null || !fastLlmService.isEnabled()
                || StringUtils.isBlank(ctx.getUserMessage()) || StringUtils.isBlank(assistantReply)) {
            return;
        }
        MemoryAddParam param;
        try {
            MemoryScope customerScope = MemoryScope.ofCustomer(ctx.getCustomerId());
            param = MemoryAddParam.builder()
                    .semanticScope(customerScope)
                    .episodicScope(customerScope)
                    .instructionScope(ctx.getBotId() != null && ctx.getBotId() > 0
                            ? MemoryScope.ofBot(ctx.getBotId()) : null)
                    .skipInstructionExtraction(true)
                    .modelPlatform(fastLlmService.getAiModel().getPlatform())
                    .modelName(fastLlmService.getAiModel().getName())
                    .userMessage(ctx.getUserMessage())
                    .assistantMessage(assistantReply)
                    .sourceMsgId(ctx.getCustomerMessageId())
                    .isFreeToken(Boolean.TRUE.equals(fastLlmService.getAiModel().getIsFree()))
                    .build();
        } catch (RuntimeException ex) {
            log.debug("Skipped async buyer memory extraction: {}", ex.getMessage());
            return;
        }
        if (!kafkaTransport() || param.getSourceMsgId() == null || param.getSourceMsgId() <= 0) {
            longTermMemoryService.asyncAdd(param);
            return;
        }
        BuyerMemoryExtractProducer producer = buyerMemoryExtractProducer == null
                ? null
                : buyerMemoryExtractProducer.getIfAvailable();
        if (producer == null) {
            log.error("Buyer memory extract transport=kafka but the producer is unavailable, fallback to async, sourceMsgId={}",
                    param.getSourceMsgId());
            longTermMemoryService.asyncAdd(param);
            return;
        }
        try {
            producer.send(param);
        } catch (RuntimeException ex) {
            log.error("Buyer memory extract kafka send failed, sourceMsgId={}, fallback to async",
                    param.getSourceMsgId(), ex);
            longTermMemoryService.asyncAdd(param);
        }
    }

    private boolean kafkaTransport() {
        return memoryExtractProperties != null
                && "kafka".equalsIgnoreCase(memoryExtractProperties.getTransport());
    }

    private String formatEpisodic(CharacterMemoryEpisodic ev) {
        if (ev.getCreateTime() != null) {
            return "[" + ev.getCreateTime().toLocalDate() + "] " + ev.getContent().trim();
        }
        return ev.getContent().trim();
    }

    private String formatPromptBlock(List<String> facts, List<String> events, List<String> instructions) {
        StringBuilder sb = new StringBuilder();
        if (!facts.isEmpty()) {
            sb.append("[买家画像记忆]\n");
            for (String f : facts) {
                sb.append("- ").append(f).append("\n");
            }
            sb.append("\n");
        }
        if (!events.isEmpty()) {
            sb.append("[买家历史交互事件]\n");
            for (String e : events) {
                sb.append("- ").append(e).append("\n");
            }
            sb.append("\n");
        }
        if (!instructions.isEmpty()) {
            sb.append("[客服口径指令（必须严格遵守）]\n");
            for (String rule : instructions) {
                sb.append("- ").append(rule).append("\n");
            }
            sb.append("\n");
        }
        return sb.toString().trim();
    }
}
