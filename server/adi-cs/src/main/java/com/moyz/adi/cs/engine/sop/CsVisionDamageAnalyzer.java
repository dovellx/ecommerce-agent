package com.moyz.adi.cs.engine.sop;

import com.moyz.adi.common.languagemodel.AbstractLLMService;
import com.moyz.adi.common.util.AdiStringUtil;
import com.moyz.adi.common.util.ImageUtil;
import com.moyz.adi.common.util.JsonUtil;
import com.moyz.adi.common.vo.ChatModelBuilderProperties;
import com.moyz.adi.cs.engine.CsModelResolver;
import dev.langchain4j.data.message.Content;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.TextContent;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.response.ChatResponse;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * 售后多模态看图定损服务：复用平台现有 Vision {@link AbstractLLMService}（{@code type=vision} 或支持 image 输入的模型）
 * 与 {@link ImageUtil#urlsToImageContent(List)} 解析买家上传的破损商品、错发商品或快递面单照片，
 * 结构化提取核验结论并自动附带至售后草稿或人工工单。
 */
@Slf4j
@Service
public class CsVisionDamageAnalyzer {

    private static final String VISION_SYSTEM_PROMPT = """
            你是电商售后视觉核验专家。请仔细检查买家上传的商品/快递面单照片，并结合买家文字描述输出严格 JSON（禁止 Markdown 包裹）：
            {
              "damageDetected": true,
              "issueType": "DAMAGED_PACKAGING|DAMAGED_PRODUCT|WRONG_ITEM|FRESH_SPOILED|WAYBILL_ONLY|UNCLEAR",
              "severity": "LOW|MEDIUM|HIGH",
              "summary": "用不超过60字客观描述图片中可见的破损、错发或面单核验情况",
              "recommendedAction": "RETURN_REFUND|REFUND_ONLY|EXCHANGE|HUMAN_REVIEW"
            }
            """;

    @Resource
    private CsModelResolver csModelResolver;

    public VisionDamageResult analyze(String userDescription, List<String> imageUrls) {
        if (CollectionUtils.isEmpty(imageUrls)) {
            return VisionDamageResult.builder().analyzed(false).build();
        }
        Optional<AbstractLLMService> visionOpt = csModelResolver.resolveVisionModel();
        if (visionOpt.isEmpty()) {
            return buildFallbackResult(userDescription, imageUrls.size());
        }
        AbstractLLMService visionService = visionOpt.get();
        String modelName = visionService.getAiModel() != null ? visionService.getAiModel().getName() : "vision";
        try {
            List<Content> imageContents = ImageUtil.urlsToImageContent(imageUrls);
            if (imageContents.isEmpty()) {
                return buildFallbackResult(userDescription, imageUrls.size());
            }
            List<Content> userContents = new ArrayList<>();
            userContents.add(TextContent.from("买家售后描述：" + StringUtils.defaultIfBlank(userDescription, "请核验图片中商品是否存在破损或发错货问题。")));
            userContents.addAll(imageContents);

            ChatModel chatModel = visionService.buildChatLLM(
                    ChatModelBuilderProperties.builder().temperature(0.2).build());
            ChatResponse response = chatModel.chat(List.of(
                    SystemMessage.from(VISION_SYSTEM_PROMPT),
                    UserMessage.from(userContents)
            ));
            if (response != null && response.aiMessage() != null && StringUtils.isNotBlank(response.aiMessage().text())) {
                VisionDamageResult parsed = parseVisionJson(response.aiMessage().text(), modelName);
                if (parsed != null) {
                    return parsed;
                }
            }
        } catch (Exception e) {
            log.warn("Vision damage analysis failed with model={}, falling back to attachment receipt: {}", modelName, e.getMessage());
        }
        return buildFallbackResult(userDescription, imageUrls.size());
    }

    static VisionDamageResult parseVisionJson(String rawText, String modelName) {
        try {
            String cleaned = AdiStringUtil.removeCodeBlock(rawText).trim();
            JsonNode root = JsonUtil.toJsonNode(cleaned);
            if (root == null || root.isMissingNode()) {
                return null;
            }
            String summary = root.path("summary").asText("").trim();
            if (StringUtils.isBlank(summary)) {
                return null;
            }
            return VisionDamageResult.builder()
                    .analyzed(true)
                    .visionModelUsed(true)
                    .visionModelName(modelName)
                    .damageDetected(root.path("damageDetected").asBoolean(true))
                    .issueType(StringUtils.defaultIfBlank(root.path("issueType").asText(""), "DAMAGED_PRODUCT"))
                    .severity(StringUtils.defaultIfBlank(root.path("severity").asText(""), "MEDIUM"))
                    .summary(summary)
                    .recommendedAction(StringUtils.defaultIfBlank(root.path("recommendedAction").asText(""), "RETURN_REFUND"))
                    .build();
        } catch (Exception e) {
            return null;
        }
    }

    private VisionDamageResult buildFallbackResult(String userDescription, int imageCount) {
        String desc = StringUtils.defaultString(userDescription);
        String issueType = "DAMAGED_PRODUCT";
        if (desc.contains("发错") || desc.contains("错发")) {
            issueType = "WRONG_ITEM";
        } else if (desc.contains("坏果") || desc.contains("化冻") || desc.contains("变质")) {
            issueType = "FRESH_SPOILED";
        }
        return VisionDamageResult.builder()
                .analyzed(true)
                .visionModelUsed(false)
                .visionModelName("ATTACHMENT_FALLBACK")
                .damageDetected(true)
                .issueType(issueType)
                .severity("MEDIUM")
                .summary("已接收买家上传的 " + imageCount + " 张售后凭证图片，已自动附带至售后申请草稿供核验。")
                .recommendedAction("RETURN_REFUND")
                .build();
    }
}
