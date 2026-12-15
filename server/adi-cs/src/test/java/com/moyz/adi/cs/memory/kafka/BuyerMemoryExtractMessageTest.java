package com.moyz.adi.cs.memory.kafka;

import com.moyz.adi.common.memory.vo.MemoryAddParam;
import com.moyz.adi.common.memory.vo.MemoryScope;
import com.moyz.adi.common.util.JsonUtil;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BuyerMemoryExtractMessageTest {

    @Test
    void roundTripKeepsTheContractFieldsAndDropsSessionState() {
        MemoryAddParam param = MemoryAddParam.builder()
                .semanticScope(MemoryScope.ofCustomer(88L))
                .episodicScope(MemoryScope.ofCustomer(88L))
                .instructionScope(MemoryScope.ofBot(12L))
                .skipInstructionExtraction(true)
                .modelPlatform("openai")
                .modelName("fast")
                .userMessage("耳机到哪了")
                .assistantMessage("正在运输")
                .sourceMsgId(501L)
                .isFreeToken(true)
                .build();

        String json = JsonUtil.toJson(BuyerMemoryExtractMessage.from(param));
        assertTrue(json.contains("\"isFreeToken\":true"));
        assertFalse(json.contains("session"));
        assertFalse(json.contains("token"));

        BuyerMemoryExtractMessage restored = JsonUtil.fromJson(json, BuyerMemoryExtractMessage.class);
        MemoryAddParam again = restored.toParam();
        assertEquals(1, restored.getSchemaVersion());
        assertEquals(88L, again.resolveSemanticScope().getScopeId());
        assertEquals(12L, again.resolveInstructionScope().getScopeId());
        assertEquals("正在运输", again.getAssistantMessage());
        assertEquals(501L, again.getSourceMsgId());
        assertTrue(again.isSkipInstructionExtraction());
        assertTrue(again.isFreeToken());
        assertNull(again.getUser());
    }
}
