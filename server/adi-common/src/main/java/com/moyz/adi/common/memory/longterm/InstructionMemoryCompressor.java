package com.moyz.adi.common.memory.longterm;

import com.moyz.adi.common.entity.CharacterMemoryInstruction;
import com.moyz.adi.common.entity.LLMCallRecord;
import com.moyz.adi.common.enums.LLMCallRecordSourceType;
import com.moyz.adi.common.helper.LLMContext;
import com.moyz.adi.common.languagemodel.AbstractLLMService;
import com.moyz.adi.common.memory.vo.InstructionCompressionDirectives;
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
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import static com.moyz.adi.common.cosntant.AdiConstant.RESPONSE_FORMAT_TYPE_JSON_OBJECT;

/**
 * 指令规则集超限时的异步压缩器：支持按 {@link MemoryScope}（CHARACTER / BOT）防抖与压缩。
 */
@Slf4j
@Component
public class InstructionMemoryCompressor {

    private static final Set<String> IN_PROGRESS = ConcurrentHashMap.newKeySet();

    @Resource
    private CharacterMemoryInstructionService characterMemoryInstructionService;
    @Resource
    private InstructionMemoryService instructionMemoryService;
    @Resource
    private LLMCallRecordService llmCallRecordService;
    @Resource
    private UserDayCostService userDayCostService;

    @Async
    public void compressAsync(MemoryAddParam request) {
        MemoryScope scope = request.resolveInstructionScope();
        if (scope == null) {
            return;
        }
        String debounceKey = scope.cacheKey();
        if (!IN_PROGRESS.add(debounceKey)) {
            log.info("Instruction compression already running for scope {}", scope);
            return;
        }
        try {
            compress(request, scope);
        } finally {
            IN_PROGRESS.remove(debounceKey);
        }
    }

    private void compress(MemoryAddParam request, MemoryScope scope) {
        List<CharacterMemoryInstruction> aliveRules = scope.isCharacter()
                ? characterMemoryInstructionService.listAllAliveByCharacter(scope.getScopeId())
                : characterMemoryInstructionService.listAllAliveByScope(scope);
        if (aliveRules.size() <= CharacterMemoryInstructionService.INJECTION_LIMIT) {
            return;
        }
        AbstractLLMService llmService =
                LLMContext.getServiceOrDefault(request.getModelPlatform(), request.getModelName());

        String rulesJson = JsonUtil.toJson(aliveRules.stream()
                .map(rule -> Map.of("uuid", rule.getUuid(), "text", rule.getContent()))
                .toList());
        SseAskParam askParam = new SseAskParam();
        askParam.setUuid(UuidUtil.createShort());
        askParam.setHttpRequestParams(ChatModelRequest.builder()
                .userMessage(LongTermMemoryPrompt.buildInstructionCompressionPrompt(rulesJson))
                .responseFormat(RESPONSE_FORMAT_TYPE_JSON_OBJECT)
                .build());
        askParam.setModelName(request.getModelName());
        askParam.setUser(request.getUser());

        long start = System.currentTimeMillis();
        ChatResponse response = llmService.chat(askParam);
        recordLlmCall(request, response, System.currentTimeMillis() - start);

        InstructionCompressionDirectives directives =
                JsonUtil.fromJson(AdiStringUtil.removeCodeBlock(response.aiMessage().text()),
                        InstructionCompressionDirectives.class);
        instructionMemoryService.applyCompressionDirectives(directives, aliveRules);
        log.info("Instruction compression applied for scope {}, rules={}, merges={}, deletes={}",
                scope, aliveRules.size(),
                directives == null || directives.getMerges() == null ? 0 : directives.getMerges().size(),
                directives == null || directives.getDeletes() == null ? 0 : directives.getDeletes().size());
    }

    private void recordLlmCall(MemoryAddParam request, ChatResponse response, long durationMs) {
        try {
            if (response == null || response.metadata() == null || response.metadata().tokenUsage() == null) {
                return;
            }
            Integer inputTokens = response.metadata().tokenUsage().inputTokenCount();
            Integer outputTokens = response.metadata().tokenUsage().outputTokenCount();
            int in = inputTokens != null ? inputTokens : 0;
            int out = outputTokens != null ? outputTokens : 0;
            if (in == 0 && out == 0) {
                return;
            }
            LLMCallRecord record = new LLMCallRecord();
            record.setUuid(UuidUtil.createShort());
            record.setSourceType(LLMCallRecordSourceType.LONG_TERM_MEMORY_ANALYSIS.getValue());
            record.setSourceId(request.getSourceMsgId() != null ? request.getSourceMsgId() : 0L);
            record.setUserId(request.resolveOwnerUserId());
            record.setModelPlatform(request.getModelPlatform());
            record.setModelName(request.getModelName());
            record.setInputTokens(in);
            record.setOutputTokens(out);
            record.setDuration(NumberUtil.saturatedCastToInt(durationMs));
            llmCallRecordService.saveAsync(record);
            if (request.getUser() != null) {
                userDayCostService.appendCostToUser(request.getUser(), in + out, request.isFreeToken());
            }
        } catch (Exception e) {
            log.error("Failed to record instruction compression LLM call", e);
        }
    }
}
