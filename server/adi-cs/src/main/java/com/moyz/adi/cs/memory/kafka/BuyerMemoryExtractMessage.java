package com.moyz.adi.cs.memory.kafka;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.moyz.adi.common.enums.MemoryScopeType;
import com.moyz.adi.common.memory.vo.MemoryAddParam;
import com.moyz.adi.common.memory.vo.MemoryScope;
import lombok.Data;
import org.apache.commons.lang3.StringUtils;

/**
 * Kafka body for one buyer-memory extraction. Session history, Redis memory,
 * instruction text and the visitor token stay off the record.
 */
@Data
public class BuyerMemoryExtractMessage {

    public static final int SCHEMA_VERSION = 1;

    private int schemaVersion = SCHEMA_VERSION;
    private Long customerId;
    private Long botId;
    private String userMessage;
    private String assistantMessage;
    private Long sourceMsgId;
    private String modelPlatform;
    private String modelName;

    @JsonProperty("isFreeToken")
    private boolean freeToken;

    private boolean skipInstructionExtraction;

    public static BuyerMemoryExtractMessage from(MemoryAddParam param) {
        MemoryScope customer = param.resolveSemanticScope();
        if (customer == null || customer.getScopeId() == null || customer.getScopeId() <= 0) {
            throw new IllegalArgumentException("customerId required");
        }
        if (param.getSourceMsgId() == null || param.getSourceMsgId() <= 0) {
            throw new IllegalArgumentException("sourceMsgId required");
        }
        if (StringUtils.isBlank(param.getUserMessage()) || StringUtils.isBlank(param.getAssistantMessage())) {
            throw new IllegalArgumentException("buyer and assistant messages required");
        }
        if (StringUtils.isBlank(param.getModelPlatform()) || StringUtils.isBlank(param.getModelName())) {
            throw new IllegalArgumentException("model platform and name required");
        }
        BuyerMemoryExtractMessage message = new BuyerMemoryExtractMessage();
        message.setSchemaVersion(SCHEMA_VERSION);
        message.setCustomerId(customer.getScopeId());
        message.setBotId(botId(param));
        message.setUserMessage(param.getUserMessage());
        message.setAssistantMessage(param.getAssistantMessage());
        message.setSourceMsgId(param.getSourceMsgId());
        message.setModelPlatform(param.getModelPlatform());
        message.setModelName(param.getModelName());
        message.setFreeToken(param.isFreeToken());
        message.setSkipInstructionExtraction(param.isSkipInstructionExtraction());
        return message;
    }

    public void requireValid() {
        if (schemaVersion != SCHEMA_VERSION) {
            throw new IllegalArgumentException("unsupported buyer memory schemaVersion: " + schemaVersion);
        }
        if (customerId == null || customerId <= 0) {
            throw new IllegalArgumentException("customerId required");
        }
        if (sourceMsgId == null || sourceMsgId <= 0) {
            throw new IllegalArgumentException("sourceMsgId required");
        }
        if (StringUtils.isBlank(userMessage) || StringUtils.isBlank(assistantMessage)) {
            throw new IllegalArgumentException("buyer and assistant messages required");
        }
        if (StringUtils.isBlank(modelPlatform) || StringUtils.isBlank(modelName)) {
            throw new IllegalArgumentException("model platform and name required");
        }
    }

    public MemoryAddParam toParam() {
        requireValid();
        MemoryScope customer = MemoryScope.ofCustomer(customerId);
        return MemoryAddParam.builder()
                .semanticScope(customer)
                .episodicScope(customer)
                .instructionScope(botId != null && botId > 0 ? MemoryScope.ofBot(botId) : null)
                .skipInstructionExtraction(skipInstructionExtraction)
                .modelPlatform(modelPlatform)
                .modelName(modelName)
                .userMessage(userMessage)
                .assistantMessage(assistantMessage)
                .sourceMsgId(sourceMsgId)
                .isFreeToken(freeToken)
                .build();
    }

    private static Long botId(MemoryAddParam param) {
        MemoryScope scope = param.resolveInstructionScope();
        if (scope == null || scope.getScopeType() != MemoryScopeType.BOT
                || scope.getScopeId() == null || scope.getScopeId() <= 0) {
            return null;
        }
        return scope.getScopeId();
    }
}
