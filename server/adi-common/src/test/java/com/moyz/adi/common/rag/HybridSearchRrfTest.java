package com.moyz.adi.common.rag;

import com.moyz.adi.common.config.AdiProperties;
import com.moyz.adi.common.enums.KbBizCategoryEnum;
import com.moyz.adi.common.mapper.DocumentSegmentMapper;
import com.moyz.adi.common.mapper.DocumentSegmentQuestionMapper;
import com.moyz.adi.common.service.KnowledgeBaseService;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Hybrid Search（pgvector + pg_trgm RRF 融合 + KB 业务分类过滤）单元测试。
 */
class HybridSearchRrfTest {

    @Test
    void rrfFusionPromotesDualChannelAgreementAndDeduplicatesBySegmentUuid() {
        HybridSearchResult vecOnlyTop = HybridSearchResult.builder()
                .segmentUuid("seg-A")
                .kbUuid("kb-1")
                .content("纯向量召回内容 A")
                .vectorScore(0.82)
                .build();
        HybridSearchResult dualHitVec = HybridSearchResult.builder()
                .segmentUuid("seg-B")
                .kbUuid("kb-1")
                .content("7天无理由退换货官方条款")
                .vectorScore(0.79)
                .build();

        HybridSearchResult dualHitKw = HybridSearchResult.builder()
                .segmentUuid("seg-B")
                .kbUuid("kb-1")
                .content("7天无理由退换货官方条款")
                .matchedQuestion("支持7天无理由退货吗？")
                .keywordScore(0.90)
                .build();
        HybridSearchResult kwOnly = HybridSearchResult.builder()
                .segmentUuid("seg-C")
                .kbUuid("kb-1")
                .content("纯关键词召回内容 C")
                .keywordScore(0.72)
                .build();

        List<HybridSearchResult> fused = RrfFusion.fuse(
                List.of(vecOnlyTop, dualHitVec),
                List.of(dualHitKw, kwOnly),
                60, 1.0, 1.0, 5
        );

        assertEquals(3, fused.size());
        // seg-B appears at rank 2 (vector) + rank 1 (keyword) -> highest RRF score!
        assertEquals("seg-B", fused.get(0).getSegmentUuid());
        assertEquals("HYBRID", fused.get(0).getRetrievalSource());
        assertEquals("支持7天无理由退货吗？", fused.get(0).getMatchedQuestion());
        assertEquals(0.79, fused.get(0).getVectorScore(), 1e-6);
        assertEquals(0.90, fused.get(0).getKeywordScore(), 1e-6);
        // RRF(seg-B) = 1/62 + 1/61 > RRF(seg-A) = 1/61
        assertTrue(fused.get(0).getRrfScore() > fused.get(1).getRrfScore());
        // Dual channel agreement boosts confidence cleanly bounded <= 1.0
        assertEquals(0.95, fused.get(0).getConfidenceScore(), 1e-6);
    }

    @Test
    void repeatedQuestionHitsCollapseBeforeRrfSoExactMatchStaysFirst() {
        HybridSearchResult loose = HybridSearchResult.builder()
                .segmentUuid("address")
                .content("改址条款")
                .vectorScore(0.77)
                .build();
        HybridSearchResult exact = HybridSearchResult.builder()
                .segmentUuid("gold")
                .content("发货条款")
                .vectorScore(1.0)
                .build();
        List<HybridSearchResult> vector = HybridSearchService.collapseBySegment(
                List.of(loose, loose, loose, loose, exact), true);
        assertEquals(List.of("gold", "address"),
                vector.stream().map(HybridSearchResult::getSegmentUuid).toList());

        List<HybridSearchResult> fused = RrfFusion.fuse(
                vector,
                List.of(
                        HybridSearchResult.builder().segmentUuid("gold").content("发货条款").keywordScore(1.0).build(),
                        HybridSearchResult.builder().segmentUuid("address").content("改址条款").keywordScore(0.62).build()),
                60, 1.0, 1.0, 4);
        assertEquals("gold", fused.get(0).getSegmentUuid());
    }

    @Test
    void hybridSearchFiltersKbByBizCategoryAndMergesKeywordChannel() {
        KnowledgeBaseService kbService = mock(KnowledgeBaseService.class);
        DocumentSegmentMapper segMapper = mock(DocumentSegmentMapper.class);
        DocumentSegmentQuestionMapper qMapper = mock(DocumentSegmentQuestionMapper.class);

        when(kbService.filterKbUuidsByCategories(eq(List.of("kb-policy", "kb-product")),
                eq(Set.of(KbBizCategoryEnum.POLICY, KbBizCategoryEnum.FAQ)), eq(true)))
                .thenReturn(List.of("kb-policy"));

        KeywordSearchHit qaHit = KeywordSearchHit.builder()
                .segmentId(10L)
                .segmentUuid("seg-policy-001")
                .kbUuid("kb-policy")
                .docUuid("doc-1")
                .content("生鲜食品不支持7天无理由退货，但享受坏果包赔保障。")
                .matchedText("生鲜水果可以退货吗？坏果怎么赔？")
                .segmentMode("qa")
                .score(0.86)
                .build();
        when(qMapper.searchQuestionsByTrgm(eq(List.of("kb-policy")), anyString(), anyList(), anyDouble(), anyInt()))
                .thenReturn(List.of(qaHit));
        when(segMapper.searchSegmentsByTrgm(eq(List.of("kb-policy")), anyString(), anyList(), anyDouble(), anyInt()))
                .thenReturn(List.of());

        HybridSearchService service = new HybridSearchService() {
            @Override
            protected List<HybridSearchResult> searchVectorChannel(String queryText, List<String> kbUuids, int candidateLimit, double minScore) {
                return List.of(HybridSearchResult.builder()
                        .segmentUuid("seg-policy-001")
                        .kbUuid("kb-policy")
                        .docUuid("doc-1")
                        .content("生鲜食品不支持7天无理由退货，但享受坏果包赔保障。")
                        .vectorScore(0.81)
                        .build());
            }
        };
        ReflectionTestUtils.setField(service, "knowledgeBaseService", kbService);
        ReflectionTestUtils.setField(service, "documentSegmentMapper", segMapper);
        ReflectionTestUtils.setField(service, "documentSegmentQuestionMapper", qMapper);
        ReflectionTestUtils.setField(service, "contentReranker", new NoOpContentReranker());
        ReflectionTestUtils.setField(service, "adiProperties", new AdiProperties());

        List<HybridSearchResult> results = service.search(
                "车厘子坏果怎么赔",
                List.of("kb-policy", "kb-product"),
                Set.of(KbBizCategoryEnum.POLICY, KbBizCategoryEnum.FAQ),
                3,
                0.55
        );

        assertEquals(1, results.size());
        assertEquals("HYBRID", results.get(0).getRetrievalSource());
        assertEquals("kb-policy", results.get(0).getKbUuid());
        verify(kbService).filterKbUuidsByCategories(
                eq(List.of("kb-policy", "kb-product")),
                eq(Set.of(KbBizCategoryEnum.POLICY, KbBizCategoryEnum.FAQ)),
                eq(true)
        );
    }

    @Test
    void queryTermExtractorFiltersStopWordsAndExtractsChineseKeywords() {
        List<String> terms = HybridSearchService.extractQueryTerms("请问7天无理由退货怎么办理？SPU-DIG-001");
        assertFalse(terms.isEmpty());
        assertFalse(terms.contains("请问"));
        assertTrue(terms.stream().anyMatch(t -> t.contains("无理由") || t.contains("退货") || t.equals("SPU-DIG-001")));
    }
}
