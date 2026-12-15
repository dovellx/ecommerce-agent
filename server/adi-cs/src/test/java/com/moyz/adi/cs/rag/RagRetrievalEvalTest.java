package com.moyz.adi.cs.rag;

import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;

import static org.junit.jupiter.api.Assertions.fail;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * 默认 mvn test 排除 rag-eval。单独跑：
 * mvn -pl adi-cs -am test -Dgroups=rag-eval -DskipITs=false
 */
@Tag("rag-eval")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class RagRetrievalEvalTest {

    @Test
    @Order(1)
    void s0Smoke() {
        assumeTrue(RagEvalEnvironment.postgresAvailable(), RagEvalEnvironment.postgresSkipReason());
        assumeTrue(RagEvalEnvironment.bgeAvailable(), RagEvalEnvironment.bgeSkipReason());
        try {
            String message = RagEvalRun.s0();
            if (message != null) {
                fail(message);
            }
        } catch (RagEvalDataset.Abort abort) {
            fail(abort.getMessage());
        }
    }

    @Test
    @Order(2)
    void g1Retrieval() {
        try {
            String message = RagEvalRun.g1();
            if (message != null) {
                fail(message);
            }
        } catch (RagEvalDataset.Abort abort) {
            fail(abort.getMessage());
        }
    }
}
