package com.acme.harness.state;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/** state 模块单测（JUnit 版，供 mvn test）。 */
class StateMachineTest {

    private final StateMachine sm = new StateMachine();

    @Test void legalTransitionAdvances() {
        var t = sm.advance(RequirementState.DESIGNING,
                RequirementState.DESIGN_REVIEW_PASSED, "评审通过", "orchestrator");
        assertEquals(RequirementState.DESIGN_REVIEW_PASSED, t.to());
    }

    @Test void illegalTransitionRejected() {
        assertThrows(IllegalStateException.class,
                () -> sm.advance(RequirementState.DESIGNING, RequirementState.COMPLETED, "跳级", "x"));
    }

    @Test void rollbackBypassesGraph() {
        var t = sm.rollback(RequirementState.TESTING, RequirementState.CODING, "测试不过");
        assertEquals(RequirementState.CODING, t.to());
    }

    @Test void persistenceRoundTrip(@org.junit.jupiter.api.io.TempDir Path dir) throws IOException {
        var s = new StateFile("000", "示例", "L3", RequirementState.REQUIREMENT_RECEIVED);
        s.apply(sm.advance(s.current, RequirementState.CLARIFYING, "启动澄清", "orchestrator"));
        s.apply(sm.advance(s.current, RequirementState.CLARIFIED, "澄清完成", "user"));
        new StateStore().save(dir, s);

        var loaded = new StateStore().load(dir);
        assertEquals(RequirementState.CLARIFIED, loaded.current);
        assertEquals(2, loaded.transitions.size());
        assertEquals("000", loaded.id);
    }
}
