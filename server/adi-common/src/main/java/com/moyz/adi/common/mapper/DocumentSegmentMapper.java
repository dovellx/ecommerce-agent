package com.moyz.adi.common.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.moyz.adi.common.entity.DocumentSegment;
import com.moyz.adi.common.rag.KeywordSearchHit;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface DocumentSegmentMapper extends BaseMapper<DocumentSegment> {

    /**
     * 按向量库条目id批量累加命中次数（text 模式段）
     */
    void incrementHitCountByEmbeddingIds(@Param("embeddingIds") List<String> embeddingIds);

    /**
     * 按段id批量累加命中次数（qa 答案 / parent_child 父段的传导累加）
     */
    void incrementHitCountByIds(@Param("ids") List<Long> ids);

    /**
     * 基于 PostgreSQL pg_trgm 的知识库分段全文/关键词检索（Hybrid Search 关键词召回通道）。
     */
    List<KeywordSearchHit> searchSegmentsByTrgm(@Param("kbUuids") List<String> kbUuids,
                                                @Param("query") String query,
                                                @Param("terms") List<String> terms,
                                                @Param("minSimilarity") double minSimilarity,
                                                @Param("limit") int limit);
}
