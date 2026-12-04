package com.moyz.adi.cs.engine.sop;

import com.moyz.adi.common.entity.AiModel;
import com.moyz.adi.common.languagemodel.AbstractLLMService;
import com.moyz.adi.cs.engine.CsModelResolver;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.ImageContent;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.response.ChatResponse;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 售后多模态看图定损单元测试：验证复用现有 Vision 模型解析买家破损图及离线降级兜底。
 */
class CsVisionDamageAnalyzerTest {

    @Test
    @SuppressWarnings("unchecked")
    void reusesEnabledVisionModelWithImageContentAndParsesDamageJson() {
        AbstractLLMService visionSvc = mock(AbstractLLMService.class);
        AiModel visionModel = new AiModel();
        visionModel.setName("qwen2-vl-7b-instruct");
        visionModel.setType("vision");
        when(visionSvc.getAiModel()).thenReturn(visionModel);

        ChatModel chatModel = mock(ChatModel.class);
        when(visionSvc.buildChatLLM(any())).thenReturn(chatModel);
        when(chatModel.chat(anyList())).thenReturn(ChatResponse.builder()
                .aiMessage(AiMessage.from("""
                        {
                          "damageDetected": true,
                          "issueType": "WRONG_ITEM",
                          "severity": "HIGH",
                          "summary": "快递面单与商品外盒型号不符，实收商品为错误颜色款式",
                          "recommendedAction": "EXCHANGE"
                        }
                        """))
                .build());

        CsModelResolver resolver = new CsModelResolver() {
            @Override
            public Optional<AbstractLLMService> resolveVisionModel() {
                return Optional.of(visionSvc);
            }
        };
        CsVisionDamageAnalyzer analyzer = new CsVisionDamageAnalyzer();
        ReflectionTestUtils.setField(analyzer, "csModelResolver", resolver);

        VisionDamageResult result = analyzer.analyze("商家发错货了，这是照片", List.of("https://cdn.example.com/wrong-item.png"));

        assertTrue(result.isAnalyzed());
        assertTrue(result.isVisionModelUsed());
        assertEquals("qwen2-vl-7b-instruct", result.getVisionModelName());
        assertEquals("WRONG_ITEM", result.getIssueType());
        assertEquals("HIGH", result.getSeverity());
        assertTrue(result.getSummary().contains("错误颜色款式"));

        ArgumentCaptor<List<ChatMessage>> captor = ArgumentCaptor.forClass(List.class);
        verify(chatModel).chat(captor.capture());
        UserMessage userMsg = (UserMessage) captor.getValue().get(1);
        assertTrue(userMsg.contents().stream().anyMatch(c -> c instanceof ImageContent));
    }

    @Test
    void degradesGracefullyWhenNoVisionModelConfigured() {
        CsModelResolver emptyResolver = new CsModelResolver() {
            @Override
            public Optional<AbstractLLMService> resolveVisionModel() {
                return Optional.empty();
            }
        };
        CsVisionDamageAnalyzer analyzer = new CsVisionDamageAnalyzer();
        ReflectionTestUtils.setField(analyzer, "csModelResolver", emptyResolver);

        VisionDamageResult result = analyzer.analyze("车厘子坏果了", List.of("https://cdn.example.com/cherry.jpg"));
        assertTrue(result.isAnalyzed());
        assertFalse(result.isVisionModelUsed());
        assertEquals("FRESH_SPOILED", result.getIssueType());
        assertTrue(result.getSummary().contains("1 张售后凭证图片"));
    }
}
