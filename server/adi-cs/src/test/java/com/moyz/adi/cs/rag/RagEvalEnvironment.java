package com.moyz.adi.cs.rag;

import com.moyz.adi.common.cosntant.AdiConstant;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.model.embedding.onnx.bgesmallzhv15.BgeSmallZhV15EmbeddingModel;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;

/** Postgres 和 bge-small-zh-v1.5 都可用才允许跑 S0 / G1。探测失败只说明跳过原因，不抛给默认测试。 */
final class RagEvalEnvironment {

    private static Boolean postgres;
    private static String postgresReason = "Postgres 未探测";
    private static Boolean bge;
    private static String bgeReason = "bge-small-zh-v1.5 未探测";
    private static EmbeddingModel model;

    private RagEvalEnvironment() {
    }

    static boolean postgresAvailable() {
        if (postgres != null) {
            return postgres;
        }
        DbSettings settings = DbSettings.fromEnv();
        try (Connection connection = DriverManager.getConnection(settings.jdbcUrl(), settings.user, settings.password)) {
            connection.setReadOnly(true);
            try (Statement statement = connection.createStatement()) {
                statement.setQueryTimeout(3);
                statement.execute("select 1");
            }
            postgres = true;
            postgresReason = "Postgres 可用";
        } catch (SQLException e) {
            postgres = false;
            postgresReason = "Postgres 不可用（" + e.getMessage() + "），跳过";
        }
        return postgres;
    }

    static boolean bgeAvailable() {
        if (bge != null) {
            return bge;
        }
        try {
            String yml = Files.readString(
                    RagEvalDataset.repoRoot().resolve("server/adi-bootstrap/src/main/resources/application-dev.yml"),
                    StandardCharsets.UTF_8);
            if (!yml.contains("embedding-model: " + AdiConstant.EmbeddingModel.BGE_SMALL_ZH_V15)
                    || !yml.contains("vector-database: pgvector")) {
                bge = false;
                bgeReason = "application-dev.yml 不是 local:bge-small-zh-v1.5 + pgvector，跳过";
                return false;
            }
            EmbeddingModel created = new BgeSmallZhV15EmbeddingModel();
            int dimension = created.embed("运费").content().dimension();
            if (dimension != AdiConstant.EmbeddingModel.BGE_SMALL_ZH_V15_DIMENSION) {
                bge = false;
                bgeReason = "bge-small-zh-v1.5 维度是 " + dimension + "，不是 512，跳过";
                return false;
            }
            model = created;
            bge = true;
            bgeReason = "bge-small-zh-v1.5 可用";
        } catch (Throwable e) {
            bge = false;
            model = null;
            bgeReason = "bge-small-zh-v1.5 不可用（" + e.getClass().getSimpleName() + ": " + e.getMessage() + "），跳过";
        }
        return bge;
    }

    static String postgresSkipReason() {
        postgresAvailable();
        return postgresReason;
    }

    static String bgeSkipReason() {
        bgeAvailable();
        return bgeReason;
    }

    static EmbeddingModel model() {
        if (!bgeAvailable() || model == null) {
            throw new RagEvalDataset.Abort(bgeReason);
        }
        return model;
    }

    static final class DbSettings {
        final String host;
        final int port;
        final String database;
        final String user;
        final String password;

        private DbSettings(String host, int port, String database, String user, String password) {
            this.host = host;
            this.port = port;
            this.database = database;
            this.user = user;
            this.password = password;
        }

        static DbSettings fromEnv() {
            return new DbSettings(
                    env("ADI_DB_HOST", "localhost"),
                    Integer.parseInt(env("ADI_DB_PORT", "5432")),
                    env("ADI_DB_NAME", "aideepin"),
                    env("ADI_DB_USERNAME", "aideepin"),
                    env("ADI_DB_PASSWORD", "aideepin_dev_pwd"));
        }

        String jdbcUrl() {
            return "jdbc:postgresql://" + host + ":" + port + "/" + database + "?connectTimeout=3&socketTimeout=60";
        }

        @Override
        public String toString() {
            return host + ":" + port + "/" + database + " user=" + user;
        }

        private static String env(String key, String fallback) {
            String value = System.getenv(key);
            return value == null || value.isBlank() ? fallback : value.trim();
        }
    }
}
