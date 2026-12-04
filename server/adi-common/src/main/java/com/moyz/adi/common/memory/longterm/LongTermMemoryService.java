package com.moyz.adi.common.memory.longterm;

import com.moyz.adi.common.entity.LLMCallRecord;
import com.moyz.adi.common.entity.User;
import com.moyz.adi.common.enums.LLMCallRecordSourceType;
import com.moyz.adi.common.helper.LLMContext;
import com.moyz.adi.common.languagemodel.AbstractLLMService;
import com.moyz.adi.common.memory.vo.BatchActionMemories;
import com.moyz.adi.common.memory.vo.ExtractedEpisodicEvent;
import com.moyz.adi.common.memory.vo.ExtractedFact;
import com.moyz.adi.common.memory.vo.ExtractedMemories;
import com.moyz.adi.common.memory.vo.MemoryAddParam;
import com.moyz.adi.common.memory.vo.MemoryScope;
import com.moyz.adi.common.service.CharacterMemoryInstructionService;
import com.moyz.adi.common.service.LLMCallRecordService;
import com.moyz.adi.common.service.UserDayCostService;
import com.moyz.adi.common.util.AdiStringUtil;
import com.moyz.adi.common.util.JsonUtil;
import com.moyz.adi.common.util.NumberUtil;
import com.moyz.adi.common.util.UuidUtil;
import com.moyz.adi.common.vo.ChatModelRequest;
import com.moyz.adi.common.vo.SseAskParam;
import dev.langchain4j.model.chat.response.ChatResponse;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

import static com.moyz.adi.common.cosntant.AdiConstant.RESPONSE_FORMAT_TYPE_JSON_OBJECT;

/**
 * 长期记忆调度器：已解耦 {@code characterId}，支持按通道独立路由至 {@link MemoryScope}：
 * <ul>
 *   <li>传统角色模式：三通道同属 {@code CHARACTER:characterId}</li>
 *   <li>电商客服模式：语义/情景画像归属 {@code CUSTOMER:customerId}，客服口径指令归属 {@code BOT:botId}</li>
 * </ul>
 */
@Slf4j
@Service
public class LongTermMemoryService {

    @Resource
    private UserDayCostService userDayCostService;
    @Resource
    private LLMCallRecordService llmCallRecordService;
    @Resource
    private SemanticMemoryService semanticMemoryService;
    @Resource
    private EpisodicMemoryService episodicMemoryService;
    @Resource
    private InstructionMemoryService instructionMemoryService;
    @Resource
    private CharacterMemoryInstructionService characterMemoryInstructionService;
    @Resource
    private InstructionMemoryCompressor instructionMemoryCompressor;

    @Async
    public void asyncAdd(MemoryAddParam request) {
        MemoryScope semanticScope = request.resolveSemanticScope();
        MemoryScope episodicScope = request.resolveEpisodicScope();
        MemoryScope instructionScope = request.resolveInstructionScope();
        log.info("Converting messages to memory, semanticScope:{}, episodicScope:{}, instructionScope:{}",
                semanticScope, episodicScope, instructionScope);
        String inputMessage = toInputMessage(request.getUserMessage(), request.getAssistantMessage());
        AbstractLLMService llmService = LLMContext.getServiceOrDefault(request.getModelPlatform(), request.getModelName());

        // ===== Stage 1: fact extraction (1 LLM call) =====
        long extractionStart = System.currentTimeMillis();
        ChatResponse response = llmService.chat(buildExtractionRequest(request, inputMessage));
        recordLlmCall(request, response, LLMCallRecordSourceType.LONG_TERM_MEMORY_EXTRACTION,
                System.currentTimeMillis() - extractionStart);

        log.info("Fact extraction response: {}", response.aiMessage().text());
        String factResponse = AdiStringUtil.removeCodeBlock(response.aiMessage().text());
        if (StringUtils.isBlank(factResponse)) {
            log.warn("Unable to extract factual information from this content");
            return;
        }
        ExtractedMemories extracted = parseExtractedMemories(factResponse);
        List<String> facts = extracted.getSemanticFacts() != null
                ? new ArrayList<>(extracted.getSemanticFacts())
                : new ArrayList<>();
        List<ExtractedEpisodicEvent> episodes = extracted.getEpisodicEvents() != null
                ? new ArrayList<>(extracted.getEpisodicEvents())
                : new ArrayList<>();
        List<String> instructions = extracted.getInstructions() != null
                ? new ArrayList<>(extracted.getInstructions())
                : new ArrayList<>();

        if (!episodes.isEmpty() && episodicScope != null) {
            try {
                episodicMemoryService.batchAdd(episodicScope,
                        request.resolveOwnerUserId(),
                        request.getSourceMsgId(),
                        episodes,
                        request.isFreeToken());
            } catch (Exception e) {
                log.error("Failed to add episodic memories for scope={}", episodicScope, e);
            }
        }

        if (CollectionUtils.isEmpty(facts)) {
            if (episodes.isEmpty() && instructions.isEmpty()) {
                log.info("No memorable info this round, skipped");
            }
        } else if (semanticScope != null) {
            dispatchSemantic(request, semanticScope, facts, llmService);
        }

        if (!instructions.isEmpty() && !request.isSkipInstructionExtraction() && instructionScope != null) {
            dispatchInstructions(request, instructionScope, instructions, llmService);
        }
    }

    private void dispatchSemantic(MemoryAddParam request, MemoryScope scope, List<String> facts, AbstractLLMService llmService) {
        MergeCandidates candidates = semanticMemoryService.searchMergeCandidates(facts, scope);
        if (candidates.isEmpty()) {
            log.info("No non-blank fact left to analyze");
            return;
        }

        String analyzePrompt = LongTermMemoryPrompt.buildBatchUpdatePrompt(candidates.factToOldMemoriesForPrompt);
        long analysisStart = System.currentTimeMillis();
        ChatResponse analyzeResp = llmService.chat(buildAnalysisRequest(request, analyzePrompt));
        recordLlmCall(request, analyzeResp, LLMCallRecordSourceType.LONG_TERM_MEMORY_ANALYSIS,
                System.currentTimeMillis() - analysisStart);

        String resp = analyzeResp.aiMessage().text();
        log.info("Batch memory analysis response: {}", resp);
        String analyzedMsg = AdiStringUtil.removeCodeBlock(resp);
        BatchActionMemories batchActions = parseBatchActions(analyzedMsg);
        if (batchActions == null || CollectionUtils.isEmpty(batchActions.getActions())) {
            log.warn("Batch memory analysis returned empty actions, raw:{}", analyzedMsg);
            return;
        }

        semanticMemoryService.applyActions(batchActions, scope, request.resolveOwnerUserId(), candidates);
    }

    private void dispatchInstructions(MemoryAddParam request, MemoryScope scope, List<String> instructions, AbstractLLMService llmService) {
        MergeCandidates candidates = instructionMemoryService.searchMergeCandidates(instructions, scope);
        if (candidates.isEmpty()) {
            log.info("No non-blank instruction left to analyze");
            return;
        }

        String analyzePrompt = LongTermMemoryPrompt.buildBatchUpdatePrompt(candidates.factToOldMemoriesForPrompt);
        long analysisStart = System.currentTimeMillis();
        ChatResponse analyzeResp = llmService.chat(buildAnalysisRequest(request, analyzePrompt));
        recordLlmCall(request, analyzeResp, LLMCallRecordSourceType.LONG_TERM_MEMORY_ANALYSIS,
                System.currentTimeMillis() - analysisStart);

        String analyzedMsg = AdiStringUtil.removeCodeBlock(analyzeResp.aiMessage().text());
        BatchActionMemories batchActions = parseBatchActions(analyzedMsg);
        if (batchActions == null || CollectionUtils.isEmpty(batchActions.getActions())) {
            log.warn("Instruction analysis returned empty actions, raw:{}", analyzedMsg);
            return;
        }

        instructionMemoryService.applyActions(batchActions, scope,
                request.resolveOwnerUserId(), request.getSourceMsgId(), candidates);

        long aliveCount = scope.isCharacter()
                ? characterMemoryInstructionService.countAliveByCharacter(scope.getScopeId())
                : characterMemoryInstructionService.countAliveByScope(scope);
        if (aliveCount > CharacterMemoryInstructionService.INJECTION_LIMIT) {
            instructionMemoryCompressor.compressAsync(request);
        }
    }

    private SseAskParam buildExtractionRequest(MemoryAddParam request, String inputMessage) {
        SseAskParam sseAskParam = new SseAskParam();
        sseAskParam.setUuid(UuidUtil.createShort());
        sseAskParam.setHttpRequestParams(
                ChatModelRequest.builder()
                        .systemMessage(LongTermMemoryPrompt.FACT_RETRIEVAL_PROMPT)
                        .userMessage(inputMessage)
                        .responseFormat(RESPONSE_FORMAT_TYPE_JSON_OBJECT)
                        .build()
        );
        sseAskParam.setModelName(request.getModelName());
        sseAskParam.setUser(request.getUser());
        return sseAskParam;
    }

    private SseAskParam buildAnalysisRequest(MemoryAddParam request, String analyzePrompt) {
        return SseAskParam.builder()
                .uuid(UuidUtil.createShort())
                .httpRequestParams(
                        ChatModelRequest.builder()
                                .userMessage(analyzePrompt)
                                .responseFormat(RESPONSE_FORMAT_TYPE_JSON_OBJECT)
                                .build()
                )
                .modelName(request.getModelName())
                .user(request.getUser())
                .build();
    }

    private void recordLlmCall(MemoryAddParam request, ChatResponse response,
                               LLMCallRecordSourceType sourceType, long durationMs) {
        int[] tokens = extractTokenUsage(response);
        LLMCallRecord record = new LLMCallRecord();
        record.setUuid(UuidUtil.createShort());
        record.setSourceType(sourceType.getValue());
        record.setSourceId(request.getSourceMsgId() != null ? request.getSourceMsgId() : 0L);
        record.setUserId(request.resolveOwnerUserId());
        record.setModelPlatform(request.getModelPlatform());
        record.setModelName(request.getModelName());
        record.setInputTokens(tokens[0]);
        record.setOutputTokens(tokens[1]);
        record.setDuration(NumberUtil.saturatedCastToInt(durationMs));
        saveCallRecord(record);
        appendCostSafely(request.getUser(), tokens[0] + tokens[1], request.isFreeToken());
    }

    private ExtractedMemories parseExtractedMemories(String raw) {
        ExtractedMemories empty = new ExtractedMemories();
        empty.setSemanticFacts(new ArrayList<>());
        empty.setEpisodicEvents(new ArrayList<>());
        empty.setInstructions(new ArrayList<>());
        if (StringUtils.isBlank(raw)) {
            return empty;
        }

        try {
            ExtractedMemories newFormat = JsonUtil.fromJson(raw, ExtractedMemories.class);
            if (newFormat != null
                    && (newFormat.getSemanticFacts() != null || newFormat.getEpisodicEvents() != null
                    || newFormat.getInstructions() != null)) {
                if (newFormat.getSemanticFacts() == null) {
                    newFormat.setSemanticFacts(new ArrayList<>());
                }
                if (newFormat.getEpisodicEvents() == null) {
                    newFormat.setEpisodicEvents(new ArrayList<>());
                }
                if (newFormat.getInstructions() == null) {
                    newFormat.setInstructions(new ArrayList<>());
                }
                return newFormat;
            }
        } catch (Exception e) {
            log.debug("New ExtractedMemories format parse failed, will try legacy. raw:{}", raw);
        }

        try {
            List<String> facts;
            if (raw.trim().startsWith("[")) {
                facts = JsonUtil.toList(raw, String.class);
            } else {
                ExtractedFact extractedFact = JsonUtil.fromJson(raw, ExtractedFact.class);
                facts = extractedFact != null ? extractedFact.getFacts() : null;
            }
            if (facts != null && !facts.isEmpty()) {
                empty.setSemanticFacts(new ArrayList<>(facts));
            } else {
                log.warn("Content cannot be parsed as facts/memories, raw content:{}", raw);
            }
        } catch (Exception e) {
            log.warn("Failed to parse extraction JSON, raw:{}, err:{}", raw, e.getMessage());
        }
        return empty;
    }

    private BatchActionMemories parseBatchActions(String json) {
        try {
            return JsonUtil.fromJson(json, BatchActionMemories.class);
        } catch (Exception e) {
            log.warn("Failed to parse BatchActionMemories, raw:{}, err:{}", json, e.getMessage());
            return null;
        }
    }

    private int[] extractTokenUsage(ChatResponse response) {
        if (response != null && response.metadata() != null && response.metadata().tokenUsage() != null) {
            return new int[]{
                    response.metadata().tokenUsage().inputTokenCount() != null
                            ? response.metadata().tokenUsage().inputTokenCount() : 0,
                    response.metadata().tokenUsage().outputTokenCount() != null
                            ? response.metadata().tokenUsage().outputTokenCount() : 0
            };
        }
        return new int[]{0, 0};
    }

    private void saveCallRecord(LLMCallRecord record) {
        if (record.getInputTokens() == 0 && record.getOutputTokens() == 0) {
            return;
        }
        try {
            llmCallRecordService.saveAsync(record);
        } catch (Exception e) {
            log.error("Failed to save LLM call record, sourceType: {}", record.getSourceType(), e);
        }
    }

    private void appendCostSafely(User user, int totalTokens, boolean isFreeToken) {
        if (user == null || totalTokens <= 0) {
            return;
        }
        try {
            userDayCostService.appendCostToUser(user, totalTokens, isFreeToken);
        } catch (Exception e) {
            log.error("Failed to append long-term memory cost for userId: {}", user.getId(), e);
        }
    }

    private String toInputMessage(String userMessage, String assistantMessage) {
        return """
                Input:
                user: %s
                assistant: %s
                """.formatted(userMessage, assistantMessage);
    }
}
