package com.moyz.adi.common.rag;

import com.moyz.adi.common.config.AdiProperties;
import com.moyz.adi.common.cosntant.AdiConstant;
import com.moyz.adi.common.entity.AiModel;
import com.moyz.adi.common.entity.ModelPlatform;
import com.moyz.adi.common.service.AiModelService;
import com.moyz.adi.common.service.ModelPlatformService;
import com.moyz.adi.common.util.JsonUtil;
import dev.langchain4j.data.document.Metadata;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.rag.content.Content;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 基于 HTTP Rerank API 的重排序实现（替换 {@link NoOpContentReranker}）。
 * <p>
 * 支持：
 * <ul>
 *   <li>硅基流动 SiliconFlow / Cohere / OpenAI 兼容协议（{@code POST /v1/rerank}，响应 {@code results[]}）</li>
 *   <li>阿里灵积 DashScope 文本重排协议（{@code POST /api/v1/services/rerank/text-rerank/text-rerank}，响应 {@code output.results[]}）</li>
 * </ul>
 * 配置优先读取 {@code adi.rag.rerank.*}，未配置 API Key 时可自动探测数据库中已启用的 {@code type='rerank'} 模型；
 * 若仍未配置、未启用或远端调用超时/失败，安全降级为原序直通返回（绝不阻塞检索链路）。
 * </p>
 */
@Slf4j
@Primary
@Component
public class HttpContentReranker implements ContentReranker {

    private static final String DEFAULT_SILICONFLOW_RERANK_URL = "https://api.siliconflow.cn/v1/rerank";
    private static final String DEFAULT_DASHSCOPE_RERANK_URL = "https://dashscope.aliyuncs.com/api/v1/services/rerank/text-rerank/text-rerank";

    @Resource
    private AdiProperties adiProperties;

    @Resource
    private RestTemplate restTemplate;

    @Autowired(required = false)
    private AiModelService aiModelService;

    @Autowired(required = false)
    private ModelPlatformService modelPlatformService;

    @Override
    public List<Content> rerank(String queryText, List<Content> contents) {
        if (StringUtils.isBlank(queryText) || CollectionUtils.isEmpty(contents) || contents.size() <= 1) {
            return contents == null ? List.of() : contents;
        }
        RerankEndpoint endpoint = resolveEndpoint();
        if (endpoint == null) {
            return contents;
        }
        try {
            List<String> documents = contents.stream()
                    .map(c -> c.textSegment() != null ? StringUtils.defaultString(c.textSegment().text()) : "")
                    .toList();
            int topN = endpoint.topN() > 0 ? Math.min(endpoint.topN(), documents.size()) : documents.size();

            Map<String, Object> body = buildRequestBody(endpoint, queryText, documents, topN);
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            headers.setBearerAuth(endpoint.apiKey());

            ResponseEntity<String> response = restTemplate.exchange(
                    endpoint.url(),
                    HttpMethod.POST,
                    new HttpEntity<>(JsonUtil.toJson(body), headers),
                    String.class
            );
            if (!response.getStatusCode().is2xxSuccessful() || StringUtils.isBlank(response.getBody())) {
                log.warn("Rerank API returned non-2xx or empty body, status={}, falling back to original order", response.getStatusCode());
                return contents;
            }
            List<RerankItem> items = parseResponse(response.getBody(), endpoint.provider());
            if (items.isEmpty()) {
                log.warn("Rerank API returned empty results, falling back to original order");
                return contents;
            }

            List<Content> reranked = new ArrayList<>(items.size());
            for (RerankItem item : items) {
                if (item.index() < 0 || item.index() >= contents.size()) {
                    continue;
                }
                Content original = contents.get(item.index());
                reranked.add(attachRerankScore(original, item.score()));
            }
            return reranked.isEmpty() ? contents : reranked;
        } catch (Exception e) {
            log.warn("Rerank HTTP call failed (provider={}, url={}), safely degrading to NoOp: {}",
                    endpoint.provider(), endpoint.url(), e.getMessage());
            return contents;
        }
    }

    /**
     * 判断当前是否已有效配置外部 Rerank 端点（便于运维观测与测试验证）。
     */
    public boolean isConfigured() {
        return resolveEndpoint() != null;
    }

    RerankEndpoint resolveEndpoint() {
        AdiProperties.Rerank cfg = adiProperties != null && adiProperties.getRag() != null
                ? adiProperties.getRag().getRerank()
                : null;
        if (cfg != null && cfg.isEnabled()) {
            String provider = StringUtils.defaultIfBlank(cfg.getProvider(), AdiConstant.ModelPlatform.SILICONFLOW).trim().toLowerCase();
            String apiKey = StringUtils.trimToEmpty(cfg.getApiKey());
            String model = StringUtils.trimToEmpty(cfg.getModel());
            String url = resolveUrl(provider, cfg.getBaseUrl());
            if (StringUtils.isNotBlank(apiKey) && StringUtils.isNotBlank(url) && StringUtils.isNotBlank(model)) {
                return new RerankEndpoint(provider, url, apiKey, model, cfg.getTopN());
            }
            // Fallback: try DB enabled rerank model if enabled=true but key/url not in yaml
            RerankEndpoint dbEndpoint = resolveFromDatabase(cfg.getTopN());
            if (dbEndpoint != null) {
                return dbEndpoint;
            }
            log.debug("adi.rag.rerank.enabled=true but apiKey/url/model incomplete, degrading to NoOp");
            return null;
        }
        return null;
    }

    private RerankEndpoint resolveFromDatabase(int topN) {
        if (aiModelService == null || modelPlatformService == null) {
            return null;
        }
        try {
            AiModel rerankModel = aiModelService.lambdaQuery()
                    .eq(AiModel::getType, AdiConstant.ModelType.RERANK)
                    .eq(AiModel::getIsEnable, true)
                    .eq(AiModel::getIsDeleted, false)
                    .orderByAsc(AiModel::getId)
                    .last("limit 1")
                    .one();
            if (rerankModel == null) {
                return null;
            }
            ModelPlatform platform = modelPlatformService.getByName(rerankModel.getPlatform());
            if (platform == null || StringUtils.isBlank(platform.getApiKey())) {
                return null;
            }
            String provider = StringUtils.defaultIfBlank(platform.getName(), AdiConstant.ModelPlatform.SILICONFLOW).toLowerCase();
            String url = resolveUrl(provider, platform.getBaseUrl());
            if (StringUtils.isBlank(url)) {
                return null;
            }
            return new RerankEndpoint(provider, url, platform.getApiKey().trim(), rerankModel.getName(), topN);
        } catch (Exception e) {
            log.debug("Failed to resolve rerank model from DB, degrading to NoOp: {}", e.getMessage());
            return null;
        }
    }

    static String resolveUrl(String provider, String configuredUrl) {
        if (StringUtils.isNotBlank(configuredUrl)) {
            String trimmed = configuredUrl.trim();
            if (AdiConstant.ModelPlatform.DASHSCOPE.equalsIgnoreCase(provider)) {
                if (trimmed.contains("text-rerank")) {
                    return trimmed;
                }
                return StringUtils.removeEnd(trimmed, "/") + "/services/rerank/text-rerank/text-rerank";
            }
            if (trimmed.endsWith("/rerank")) {
                return trimmed;
            }
            return StringUtils.removeEnd(trimmed, "/") + "/rerank";
        }
        if (AdiConstant.ModelPlatform.DASHSCOPE.equalsIgnoreCase(provider)) {
            return DEFAULT_DASHSCOPE_RERANK_URL;
        }
        return DEFAULT_SILICONFLOW_RERANK_URL;
    }

    private Map<String, Object> buildRequestBody(RerankEndpoint endpoint, String queryText, List<String> documents, int topN) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", endpoint.model());
        if (AdiConstant.ModelPlatform.DASHSCOPE.equalsIgnoreCase(endpoint.provider())) {
            Map<String, Object> input = new LinkedHashMap<>();
            input.put("query", queryText);
            input.put("documents", documents);
            body.put("input", input);

            Map<String, Object> parameters = new LinkedHashMap<>();
            parameters.put("top_n", topN);
            parameters.put("return_documents", false);
            body.put("parameters", parameters);
        } else {
            body.put("query", queryText);
            body.put("documents", documents);
            body.put("top_n", topN);
            body.put("return_documents", false);
        }
        return body;
    }

    static List<RerankItem> parseResponse(String responseBody, String provider) {
        JsonNode root = JsonUtil.toJsonNode(responseBody);
        if (root == null || root.isMissingNode()) {
            return List.of();
        }
        JsonNode resultsNode = AdiConstant.ModelPlatform.DASHSCOPE.equalsIgnoreCase(provider)
                ? root.path("output").path("results")
                : root.path("results");
        if (resultsNode == null || !resultsNode.isArray()) {
            resultsNode = root.path("results");
        }
        if (resultsNode == null || !resultsNode.isArray()) {
            resultsNode = root.path("output").path("results");
        }
        if (resultsNode == null || !resultsNode.isArray()) {
            return List.of();
        }
        List<RerankItem> items = new ArrayList<>();
        for (JsonNode item : resultsNode) {
            if (item == null || !item.has("index")) {
                continue;
            }
            int idx = item.path("index").asInt(-1);
            double score = item.has("relevance_score")
                    ? item.path("relevance_score").asDouble(0.0)
                    : item.path("score").asDouble(0.0);
            if (idx >= 0) {
                items.add(new RerankItem(idx, score));
            }
        }
        items.sort(Comparator.comparingDouble(RerankItem::score).reversed());
        return items;
    }

    private Content attachRerankScore(Content original, double score) {
        TextSegment seg = original.textSegment();
        if (seg == null) {
            return original;
        }
        Map<String, Object> metaMap = new HashMap<>(seg.metadata() != null ? seg.metadata().toMap() : Map.of());
        metaMap.put(AdiConstant.MetadataKey.RERANK_SCORE, score);
        return Content.from(TextSegment.from(seg.text(), new Metadata(metaMap)));
    }

    record RerankEndpoint(String provider, String url, String apiKey, String model, int topN) {
    }

    record RerankItem(int index, double score) {
    }
}
