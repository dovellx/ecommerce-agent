package com.moyz.adi.common.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.moyz.adi.common.entity.DocumentSegmentQuestion;
import com.moyz.adi.common.rag.KeywordSearchHit;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface DocumentSegmentQuestionMapper extends BaseMapper<DocumentSegmentQuestion> {

    /**
     * 按向量库条目id批量累加命中次数（qa 模式问题）
     */
    void incrementHitCountByEmbeddingIds(@Param("embeddingIds") List<String> embeddingIds);

    /**
     * 基于 PostgreSQL pg_trgm 的 QA 问题库关键词检索（命中后展开关联答案分段）。
     */
    List<KeywordSearchHit> searchQuestionsByTrgm(@Param("kbUuids") List<String> kbUuids,
                                                 @Param("query") String query,
                                                 @Param("terms") List<String> terms,
                                                 @Param("minSimilarity") double minSimilarity,
                                                 @Param("limit") int limit);
}
