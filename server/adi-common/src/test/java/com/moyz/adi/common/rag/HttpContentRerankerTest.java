package com.moyz.adi.common.rag;

import com.moyz.adi.common.config.AdiProperties;
import com.moyz.adi.common.cosntant.AdiConstant;
import dev.langchain4j.data.document.Metadata;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.rag.content.Content;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@link HttpContentReranker} 单元测试：验证硅基流动/灵积协议适配、分数标注与未配置/异常安全降级。
 */
class HttpContentRerankerTest {

    private RestTemplate restTemplate;
    private AdiProperties adiProperties;
    private HttpContentReranker reranker;

    @BeforeEach
    void setup() {
        restTemplate = mock(RestTemplate.class);
        adiProperties = new AdiProperties();
        reranker = new HttpContentReranker();
        ReflectionTestUtils.setField(reranker, "restTemplate", restTemplate);
        ReflectionTestUtils.setField(reranker, "adiProperties", adiProperties);
    }

    @Test
    void disabledRerankerSafelyDegradesToNoOpWithoutHttpCall() {
        List<Content> input = List.of(content("doc-1"), content("doc-2"));
        assertFalse(reranker.isConfigured());

        List<Content> result = reranker.rerank("退货政策", input);

        assertEquals(2, result.size());
        assertEquals("doc-1", result.get(0).textSegment().text());
        assertEquals("doc-2", result.get(1).textSegment().text());
        verify(restTemplate, never()).exchange(anyString(), any(), any(), eq(String.class));
    }

    @Test
    void siliconFlowRerankReordersAndStampsRerankScore() {
        AdiProperties.Rerank cfg = adiProperties.getRag().getRerank();
        cfg.setEnabled(true);
        cfg.setProvider("siliconflow");
        cfg.setApiKey("sk-test-sf");
        cfg.setModel("BAAI/bge-reranker-v2-m3");
        cfg.setTopN(2);
        assertTrue(reranker.isConfigured());

        String sfResp = """
                {
                  "results": [
                    {"index": 1, "relevance_score": 0.96},
                    {"index": 0, "relevance_score": 0.42}
                  ]
                }
                """;
        when(restTemplate.exchange(eq("https://api.siliconflow.cn/v1/rerank"),
                eq(HttpMethod.POST), any(HttpEntity.class), eq(String.class)))
                .thenReturn(new ResponseEntity<>(sfResp, HttpStatus.OK));

        List<Content> input = List.of(content("运费标准说明"), content("7天无理由退货规则详情"));
        List<Content> reranked = reranker.rerank("支持7天无理由退货吗", input);

        assertEquals(2, reranked.size());
        assertEquals("7天无理由退货规则详情", reranked.get(0).textSegment().text());
        assertEquals(0.96, ((Number) reranked.get(0).textSegment().metadata().toMap()
                .get(AdiConstant.MetadataKey.RERANK_SCORE)).doubleValue(), 1e-6);
        assertEquals("运费标准说明", reranked.get(1).textSegment().text());
    }

    @Test
    void dashScopeRerankParsesOutputResultsEnvelope() {
        AdiProperties.Rerank cfg = adiProperties.getRag().getRerank();
        cfg.setEnabled(true);
        cfg.setProvider("dashscope");
        cfg.setApiKey("sk-test-ds");
        cfg.setModel("gte-rerank");
        cfg.setTopN(3);

        String dsResp = """
                {
                  "output": {
                    "results": [
                      {"index": 2, "relevance_score": 0.91},
                      {"index": 0, "relevance_score": 0.65}
                    ]
                  }
                }
                """;
        when(restTemplate.exchange(
                eq("https://dashscope.aliyuncs.com/api/v1/services/rerank/text-rerank/text-rerank"),
                eq(HttpMethod.POST), any(HttpEntity.class), eq(String.class)))
                .thenReturn(new ResponseEntity<>(dsResp, HttpStatus.OK));

        List<Content> input = List.of(content("发票规则"), content("发货时效"), content("生鲜坏果包赔规则"));
        List<Content> reranked = reranker.rerank("车厘子坏果怎么赔", input);

        assertEquals(2, reranked.size());
        assertEquals("生鲜坏果包赔规则", reranked.get(0).textSegment().text());
        assertEquals("发票规则", reranked.get(1).textSegment().text());
    }

    @Test
    void httpFailureSafelyDegradesToOriginalOrder() {
        AdiProperties.Rerank cfg = adiProperties.getRag().getRerank();
        cfg.setEnabled(true);
        cfg.setProvider("siliconflow");
        cfg.setApiKey("sk-test-sf");
        cfg.setModel("BAAI/bge-reranker-v2-m3");

        when(restTemplate.exchange(anyString(), eq(HttpMethod.POST), any(HttpEntity.class), eq(String.class)))
                .thenThrow(new RestClientException("Connection timed out"));

        List<Content> input = List.of(content("first"), content("second"));
        List<Content> result = reranker.rerank("query", input);

        assertEquals(2, result.size());
        assertEquals("first", result.get(0).textSegment().text());
        assertEquals("second", result.get(1).textSegment().text());
    }

    private static Content content(String text) {
        return Content.from(TextSegment.from(text, new Metadata(Map.of(AdiConstant.MetadataKey.KB_UUID, "kb-1"))));
    }
}
