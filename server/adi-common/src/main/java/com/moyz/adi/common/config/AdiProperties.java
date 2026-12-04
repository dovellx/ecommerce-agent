package com.moyz.adi.common.config;

import com.moyz.adi.common.cosntant.AdiConstant;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@ConfigurationProperties("adi")
@Data
public class AdiProperties {

    private String host;

    private String frontendUrl;

    private String backendUrl;

    private Proxy proxy;

    private String embeddingModel;

    private String vectorDatabase;

    private String graphDatabase;

    private Datasource datasource;

    private Encrypt encrypt;

    /**
     * 长期记忆相关配置 | Long-term memory settings.
     */
    private Memory memory = new Memory();

    /**
     * RAG 检索与重排序配置 | Hybrid RAG & Rerank settings.
     */
    private Rag rag = new Rag();

    @Data
    public static class Proxy {
        private boolean enable;
        private String host;
        private int httpPort;
    }

    @Data
    public static class Datasource {
        private Neo4j neo4j;
    }

    @Data
    public static class Neo4j {
        private String host;
        private int port;
        private String username;
        private String password;
        private String database;
    }

    @Data
    public static class Encrypt {
        private String aesKey;
    }

    /**
     * 长期记忆配置项。
     * <p>
     * Long-term memory configuration.
     */
    @Data
    public static class Memory {
        /**
         * 向量检索旧记忆时的最低相似度阈值。默认 {@link AdiConstant#LONG_TERM_MEMORY_MIN_SCORE_DEFAULT}。
         * <p>
         * Minimum similarity score for retrieving existing memories during extraction.
         */
        private double minScore = AdiConstant.LONG_TERM_MEMORY_MIN_SCORE_DEFAULT;

        /**
         * 短期记忆在 Redis 中的默认过期时长（小时），默认 24 小时。
         * <p>
         * Default TTL in hours for short-term chat memory stored in Redis.
         */
        private long shortTermTtlHours = 24L;
    }

    @Data
    public static class Rag {
        private Rerank rerank = new Rerank();
        private Hybrid hybrid = new Hybrid();
    }

    /**
     * 外部 HTTP Rerank 模型配置（支持硅基流动 SiliconFlow / 阿里灵积 DashScope / Cohere 兼容协议）。
     * 未启用或未配置 API Key 时安全降级为 NoOp 直通返回。
     */
    @Data
    public static class Rerank {
        private boolean enabled = false;
        /**
         * 平台类型：siliconflow | dashscope | cohere | openai-compatible
         */
        private String provider = "siliconflow";
        private String baseUrl = "";
        private String apiKey = "";
        private String model = "BAAI/bge-reranker-v2-m3";
        private int topN = 5;
        private int timeoutMs = 5000;
    }

    /**
     * Hybrid Search（pgvector 语义 + pg_trgm 全文关键词 RRF 融合）配置。
     */
    @Data
    public static class Hybrid {
        private boolean enabled = true;
        /**
         * Reciprocal Rank Fusion 平滑常数 k（默认 60）
         */
        private int rrfK = 60;
        private double vectorWeight = 1.0D;
        private double keywordWeight = 1.0D;
        private double minTrgmSimilarity = 0.1D;
        private int candidateMultiplier = 3;
    }
}
