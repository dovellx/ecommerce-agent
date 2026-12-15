package com.moyz.adi.cs.rag;

import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.config.GlobalConfig;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.BlockAttackInnerInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.DynamicTableNameInnerInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import com.baomidou.mybatisplus.spring.MybatisSqlSessionFactoryBean;
import com.moyz.adi.common.config.AdiProperties;
import com.moyz.adi.common.config.EmbeddingTableNameHandler;
import com.moyz.adi.common.cosntant.AdiConstant;
import com.moyz.adi.common.enums.KbBizCategoryEnum;
import com.moyz.adi.common.mapper.DocumentSegmentChildChunkMapper;
import com.moyz.adi.common.mapper.DocumentSegmentMapper;
import com.moyz.adi.common.mapper.DocumentSegmentQuestionMapper;
import com.moyz.adi.common.mapper.KnowledgeBaseMapper;
import com.moyz.adi.common.rag.ContentReranker;
import com.moyz.adi.common.rag.EmbeddingRag;
import com.moyz.adi.common.rag.EmbeddingRagContext;
import com.moyz.adi.common.rag.HybridSearchResult;
import com.moyz.adi.common.rag.HybridSearchService;
import com.moyz.adi.common.rag.NoOpContentReranker;
import com.moyz.adi.common.rag.SegmentExpandProcessor;
import com.moyz.adi.common.service.DocumentSegmentChildChunkService;
import com.moyz.adi.common.service.DocumentSegmentQuestionService;
import com.moyz.adi.common.service.DocumentSegmentService;
import com.moyz.adi.common.service.KnowledgeBaseService;
import com.moyz.adi.common.util.AdiPropertiesUtil;
import com.moyz.adi.common.util.JsonUtil;
import com.moyz.adi.common.util.SpringUtil;
import com.moyz.adi.cs.engine.CsSessionContext;
import com.moyz.adi.cs.engine.faq.CsFaqFastScreenService;
import com.moyz.adi.cs.engine.faq.FaqMatchResult;
import com.moyz.adi.cs.entity.CsBot;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.store.embedding.EmbeddingStore;
import dev.langchain4j.store.embedding.pgvector.PgVectorEmbeddingStore;
import org.apache.ibatis.session.SqlSessionFactory;
import org.mybatis.spring.mapper.MapperFactoryBean;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import javax.sql.DataSource;
import java.lang.reflect.Field;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 只读的检索切片。不启动 Initializer、不建向量表、不建 Apache AGE 图，连接是 read-only。
 * A2 在测评子类里把 searchVectorChannel 覆写成空列表，生产类的默认路径不动。
 */
final class RagEvalHarness implements AutoCloseable {

    private static final Pattern TABLE_NAME = Pattern.compile("^[a-z0-9_]+$");

    private final AnnotationConfigApplicationContext context;
    private final AdiProperties properties;
    private final String vectorTable;
    private final ObservedHybridSearch probing;
    private final ObservedHybridSearch keywordOnly;
    private final CsFaqFastScreenService faq;
    private final KnowledgeBaseService knowledgeBase;
    private final Map<String, String> categories;

    private RagEvalHarness(AnnotationConfigApplicationContext context, AdiProperties properties, String vectorTable,
                           ObservedHybridSearch probing, ObservedHybridSearch keywordOnly,
                           CsFaqFastScreenService faq, KnowledgeBaseService knowledgeBase,
                           Map<String, String> categories) {
        this.context = context;
        this.properties = properties;
        this.vectorTable = vectorTable;
        this.probing = probing;
        this.keywordOnly = keywordOnly;
        this.faq = faq;
        this.knowledgeBase = knowledgeBase;
        this.categories = categories;
    }

    static RagEvalHarness open(EmbeddingModel model) {
        AdiProperties properties = new AdiProperties();
        properties.setEmbeddingModel(AdiConstant.EmbeddingModel.BGE_SMALL_ZH_V15);
        properties.setVectorDatabase("pgvector");
        var suffix = AdiPropertiesUtil.getSuffixAndDimension(properties);
        if (suffix.getRight() != AdiConstant.EmbeddingModel.BGE_SMALL_ZH_V15_DIMENSION) {
            throw new RagEvalDataset.Abort("bge-small-zh-v1.5 的维度不是 512");
        }
        String vectorTable = "adi_knowledge_base_embedding_" + suffix.getLeft();
        if (!TABLE_NAME.matcher(vectorTable).matches()) {
            throw new RagEvalDataset.Abort("向量表名不合法: " + vectorTable);
        }
        AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();
        try {
            Slice.settings = RagEvalEnvironment.DbSettings.fromEnv();
            context.register(Slice.class);
            context.refresh();
            DataSource dataSource = context.getBean(DataSource.class);
            EmbeddingStore<TextSegment> store = PgVectorEmbeddingStore.datasourceBuilder()
                    .datasource(dataSource)
                    .table(vectorTable)
                    .dimension(suffix.getRight())
                    .useIndex(false)
                    .createTable(false)
                    .dropTableFirst(false)
                    .skipCreateVectorExtension(true)
                    .build();
            KnowledgeBaseService knowledgeBase = new KnowledgeBaseService();
            ReflectionTestUtils.setField(knowledgeBase, "baseMapper", context.getBean(KnowledgeBaseMapper.class));
            ObservedHybridSearch probing = new ProbingHybridSearch();
            ObservedHybridSearch keywordOnly = new KeywordOnlyHybridSearch();
            wire(probing, knowledgeBase, context, properties);
            wire(keywordOnly, knowledgeBase, context, properties);
            CsFaqFastScreenService faq = new CsFaqFastScreenService();
            ReflectionTestUtils.setField(faq, "hybridSearchService", probing);
            ReflectionTestUtils.setField(faq, "documentSegmentQuestionService",
                    context.getBean(DocumentSegmentQuestionService.class));
            ReflectionTestUtils.setField(faq, "documentSegmentService", context.getBean(DocumentSegmentService.class));
            EmbeddingRagContext.add(new EmbeddingRag(AdiConstant.RetrieveContentFrom.KNOWLEDGE_BASE, model, store));
            Map<String, String> categories = loadCategories(dataSource);
            return new RagEvalHarness(context, properties, vectorTable, probing, keywordOnly, faq, knowledgeBase, categories);
        } catch (RuntimeException e) {
            closeQuietly(context);
            AdiPropertiesUtil.EMBEDDING_TABLE_SUFFIX = "";
            clearRag();
            clearSpringUtil();
            throw e;
        }
    }

    ObservedHybridSearch probing() {
        return probing;
    }

    ObservedHybridSearch keywordOnly() {
        return keywordOnly;
    }

    AdiProperties properties() {
        return properties;
    }

    String vectorTable() {
        return vectorTable;
    }

    String hybridConfig() {
        AdiProperties.Hybrid hybrid = properties.getRag().getHybrid();
        return "enabled=" + hybrid.isEnabled()
                + ", rrfK=" + hybrid.getRrfK()
                + ", vectorWeight=" + hybrid.getVectorWeight()
                + ", keywordWeight=" + hybrid.getKeywordWeight()
                + ", minTrgmSimilarity=" + hybrid.getMinTrgmSimilarity()
                + ", candidateMultiplier=" + hybrid.getCandidateMultiplier();
    }

    String rerankConfig() {
        AdiProperties.Rerank rerank = properties.getRag().getRerank();
        boolean runnable = rerank.isEnabled() && rerank.getApiKey() != null && !rerank.getApiKey().isBlank();
        return "enabled=" + rerank.isEnabled() + ", model=" + rerank.getModel()
                + (runnable ? "" : "，A5 未跑（没有 api key 或重排未开启）");
    }

    List<String> strictKbUuids(String kbUuid, Collection<KbBizCategoryEnum> categories) {
        return knowledgeBase.filterKbUuidsByCategories(List.of(kbUuid), categories, false);
    }

    String categoryOf(String kbUuid) {
        return categories.get(kbUuid);
    }

    FaqMatchResult fastScreen(String query, String kbUuid, double threshold) {
        CsBot bot = new CsBot();
        ObjectNode policy = JsonUtil.getObjectMapper().createObjectNode();
        policy.put("faq_fast_threshold", threshold);
        bot.setHandoffPolicy(policy);
        ArrayNode kbs = JsonUtil.getObjectMapper().createArrayNode();
        kbs.add(kbUuid);
        bot.setKbUuids(kbs);
        CsSessionContext session = CsSessionContext.builder().userMessage(query).bot(bot).build();
        return faq.tryFastScreen(session, List.of(kbUuid));
    }

    IndexHealth inspect(Collection<String> segmentUuids) {
        List<String> uuids = segmentUuids.stream().filter(RagEvalDataset::isSegmentUuid).distinct().toList();
        if (uuids.isEmpty()) {
            return new IndexHealth(false, "没有可核对的段 uuid", 0, 0, 0, 0, 0);
        }
        try (Connection connection = context.getBean(DataSource.class).getConnection()) {
            connection.setReadOnly(true);
            Map<String, String> docsBySegment = selectDocs(connection, uuids);
            List<String> missing = uuids.stream().filter(uuid -> !docsBySegment.containsKey(uuid)).toList();
            if (!missing.isEmpty()) {
                return new IndexHealth(false, "对照表段 uuid 在 adi_document_segment 中找不到: " + missing, 0, 0, 0, 0, 0);
            }
            List<String> docs = docsBySegment.values().stream().distinct().toList();
            Counts segments = count(connection, """
                    select count(*) as row_count,
                           count(*) filter (where embedding_id is not null and embedding_id <> '') as embedded
                    from adi_document_segment
                    where is_deleted = false and doc_uuid in (%s)
                    """.formatted(placeholders(docs.size())), docs);
            Counts questions = count(connection, """
                    select count(*) as row_count,
                           count(*) filter (where embedding_id is not null and embedding_id <> '') as embedded
                    from adi_document_segment_question
                    where is_deleted = false and doc_uuid in (%s)
                    """.formatted(placeholders(docs.size())), docs);
            int vectorRows = countOne(connection, """
                    select count(*)
                    from %s e
                    join adi_document_segment_question q on q.embedding_id = e.embedding_id::text
                    where q.is_deleted = false and q.doc_uuid in (%s)
                    """.formatted(vectorTable, placeholders(docs.size())), docs);
            boolean ok = segments.embedded == 0
                    && questions.embedded == questions.rows
                    && vectorRows == questions.rows
                    && questions.rows > 0;
            String line = "questions embedded " + questions.embedded + "/" + questions.rows
                    + "，answers_embedded " + segments.embedded + "/" + segments.rows
                    + "，vector rows " + vectorRows
                    + (ok ? "" : "，未通过");
            return new IndexHealth(ok, line, questions.rows, questions.embedded, segments.rows, segments.embedded, vectorRows);
        } catch (SQLException e) {
            return new IndexHealth(false, "L0 SQL 失败: " + e.getMessage(), 0, 0, 0, 0, 0);
        }
    }

    @Override
    public void close() {
        closeQuietly(context);
        AdiPropertiesUtil.EMBEDDING_TABLE_SUFFIX = "";
        clearRag();
        clearSpringUtil();
        Slice.settings = null;
    }

    private static void wire(HybridSearchService service, KnowledgeBaseService knowledgeBase,
                             AnnotationConfigApplicationContext context, AdiProperties properties) {
        ReflectionTestUtils.setField(service, "knowledgeBaseService", knowledgeBase);
        ReflectionTestUtils.setField(service, "documentSegmentMapper", context.getBean(DocumentSegmentMapper.class));
        ReflectionTestUtils.setField(service, "documentSegmentQuestionMapper",
                context.getBean(DocumentSegmentQuestionMapper.class));
        ReflectionTestUtils.setField(service, "contentReranker", context.getBean(ContentReranker.class));
        ReflectionTestUtils.setField(service, "adiProperties", properties);
    }

    private static Map<String, String> loadCategories(DataSource dataSource) {
        Map<String, String> categories = new LinkedHashMap<>();
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "select uuid, biz_category from adi_knowledge_base where is_deleted = false");
             ResultSet rows = statement.executeQuery()) {
            while (rows.next()) {
                categories.put(rows.getString(1), rows.getString(2));
            }
        } catch (SQLException e) {
            throw new RagEvalDataset.Abort("读取知识库分类失败: " + e.getMessage());
        }
        return categories;
    }

    private static Map<String, String> selectDocs(Connection connection, List<String> uuids) throws SQLException {
        Map<String, String> docs = new LinkedHashMap<>();
        String sql = "select uuid, doc_uuid from adi_document_segment where is_deleted = false and uuid in ("
                + placeholders(uuids.size()) + ")";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            bind(statement, uuids);
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    docs.put(rows.getString(1), rows.getString(2));
                }
            }
        }
        return docs;
    }

    private static Counts count(Connection connection, String sql, List<String> docs) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            bind(statement, docs);
            try (ResultSet rows = statement.executeQuery()) {
                rows.next();
                return new Counts(rows.getInt(1), rows.getInt(2));
            }
        }
    }

    private static int countOne(Connection connection, String sql, List<String> docs) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            bind(statement, docs);
            try (ResultSet rows = statement.executeQuery()) {
                rows.next();
                return rows.getInt(1);
            }
        }
    }

    private static void bind(PreparedStatement statement, List<String> values) throws SQLException {
        for (int i = 0; i < values.size(); i++) {
            statement.setString(i + 1, values.get(i));
        }
    }

    private static String placeholders(int n) {
        return String.join(",", Collections.nCopies(n, "?"));
    }

    private static void closeQuietly(AnnotationConfigApplicationContext context) {
        if (context != null) {
            context.close();
        }
    }

    private static void clearRag() {
        try {
            Field field = EmbeddingRagContext.class.getDeclaredField("NAME_TO_RAG");
            field.setAccessible(true);
            ((Map<?, ?>) field.get(null)).clear();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void clearSpringUtil() {
        try {
            Field field = SpringUtil.class.getDeclaredField("applicationContext");
            field.setAccessible(true);
            field.set(null, null);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    abstract static class ObservedHybridSearch extends HybridSearchService {
        private boolean vectorChannelNonEmpty;

        boolean vectorChannelNonEmpty() {
            return vectorChannelNonEmpty;
        }

        void vectorChannelNonEmpty(boolean value) {
            vectorChannelNonEmpty = value;
        }
    }

    static final class ProbingHybridSearch extends ObservedHybridSearch {
        @Override
        protected List<HybridSearchResult> searchVectorChannel(String queryText, List<String> kbUuids,
                                                               int candidateLimit, double minScore) {
            List<HybridSearchResult> hits = super.searchVectorChannel(queryText, kbUuids, candidateLimit, minScore);
            vectorChannelNonEmpty(hits != null && !hits.isEmpty());
            return hits;
        }
    }

    /** 向量通道强制为空，只留关键词。不改 HybridSearchService 的默认实现。 */
    static final class KeywordOnlyHybridSearch extends ObservedHybridSearch {
        @Override
        protected List<HybridSearchResult> searchVectorChannel(String queryText, List<String> kbUuids,
                                                               int candidateLimit, double minScore) {
            vectorChannelNonEmpty(false);
            return List.of();
        }
    }

    record IndexHealth(boolean ok, String line, int questions, int embedded, int answers, int answersEmbedded,
                       int vectorRows) {
    }

    private record Counts(int rows, int embedded) {
    }

    @Configuration
    public static class Slice {
        static volatile RagEvalEnvironment.DbSettings settings;

        @Bean
        public DataSource dataSource() {
            RagEvalEnvironment.DbSettings current = settings;
            if (current == null) {
                throw new IllegalStateException("rag-eval 数据源未设置");
            }
            HikariConfig config = new HikariConfig();
            config.setJdbcUrl(current.jdbcUrl());
            config.setUsername(current.user);
            config.setPassword(current.password);
            config.setReadOnly(true);
            config.setAutoCommit(true);
            config.setMaximumPoolSize(4);
            config.setMinimumIdle(0);
            config.setConnectionTimeout(5000);
            config.setValidationTimeout(3000);
            config.setInitializationFailTimeout(5000);
            config.setPoolName("rag-eval-ro");
            return new HikariDataSource(config);
        }

        @Bean
        public SqlSessionFactory sqlSessionFactory(DataSource dataSource) throws Exception {
            MybatisSqlSessionFactoryBean bean = new MybatisSqlSessionFactoryBean();
            bean.setDataSource(dataSource);
            MybatisPlusInterceptor interceptor = new MybatisPlusInterceptor();
            interceptor.addInnerInterceptor(new PaginationInnerInterceptor(DbType.POSTGRE_SQL));
            interceptor.addInnerInterceptor(new BlockAttackInnerInterceptor());
            DynamicTableNameInnerInterceptor dynamic = new DynamicTableNameInnerInterceptor();
            dynamic.setTableNameHandler(new EmbeddingTableNameHandler("adi_knowledge_base_embedding"));
            interceptor.addInnerInterceptor(dynamic);
            bean.setPlugins(interceptor);
            MybatisConfiguration configuration = new MybatisConfiguration();
            configuration.setMapUnderscoreToCamelCase(true);
            bean.setConfiguration(configuration);
            GlobalConfig global = new GlobalConfig();
            global.setBanner(false);
            bean.setGlobalConfig(global);
            PathMatchingResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();
            bean.setMapperLocations(resources(resolver,
                    "classpath*:/mapper/DocumentSegmentMapper.xml",
                    "classpath*:/mapper/DocumentSegmentQuestionMapper.xml",
                    "classpath*:/mapper/DocumentSegmentChildChunkMapper.xml"));
            return bean.getObject();
        }

        @Bean
        public MapperFactoryBean<KnowledgeBaseMapper> knowledgeBaseMapper(SqlSessionFactory sqlSessionFactory) {
            return mapper(KnowledgeBaseMapper.class, sqlSessionFactory);
        }

        @Bean
        public MapperFactoryBean<DocumentSegmentMapper> documentSegmentMapper(SqlSessionFactory sqlSessionFactory) {
            return mapper(DocumentSegmentMapper.class, sqlSessionFactory);
        }

        @Bean
        public MapperFactoryBean<DocumentSegmentQuestionMapper> documentSegmentQuestionMapper(SqlSessionFactory sqlSessionFactory) {
            return mapper(DocumentSegmentQuestionMapper.class, sqlSessionFactory);
        }

        @Bean
        public MapperFactoryBean<DocumentSegmentChildChunkMapper> documentSegmentChildChunkMapper(SqlSessionFactory sqlSessionFactory) {
            return mapper(DocumentSegmentChildChunkMapper.class, sqlSessionFactory);
        }

        @Bean
        public DocumentSegmentQuestionService documentSegmentQuestionService() {
            return new DocumentSegmentQuestionService();
        }

        @Bean
        public DocumentSegmentChildChunkService documentSegmentChildChunkService() {
            return new DocumentSegmentChildChunkService();
        }

        @Bean
        public DocumentSegmentService documentSegmentService() {
            return new DocumentSegmentService();
        }

        @Bean
        public ContentReranker contentReranker() {
            return new NoOpContentReranker();
        }

        @Bean
        public SegmentExpandProcessor segmentExpandProcessor() {
            return new SegmentExpandProcessor();
        }

        @Bean
        public SpringUtil springUtil() {
            return new SpringUtil();
        }

        private static <T> MapperFactoryBean<T> mapper(Class<T> type, SqlSessionFactory sqlSessionFactory) {
            MapperFactoryBean<T> factory = new MapperFactoryBean<>(type);
            factory.setSqlSessionFactory(sqlSessionFactory);
            return factory;
        }

        private static Resource[] resources(PathMatchingResourcePatternResolver resolver, String... patterns) throws Exception {
            List<Resource> all = new ArrayList<>();
            for (String pattern : patterns) {
                Resource[] found = resolver.getResources(pattern);
                if (found.length == 0) {
                    throw new IllegalStateException("找不到 " + pattern);
                }
                Collections.addAll(all, found);
            }
            return all.toArray(Resource[]::new);
        }
    }
}
