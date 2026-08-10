package com.acme.harness.orchestrator;

import static org.junit.jupiter.api.Assertions.*;

import com.acme.harness.agent.Agent;
import com.acme.harness.agent.AgentContext;
import com.acme.harness.agent.AgentContext.ComplexityLevel;
import com.acme.harness.agent.AgentResult;
import com.acme.harness.gate.EvalGate;
import com.acme.harness.gate.Gate;
import com.acme.harness.gate.ReviewGate;
import com.acme.harness.gate.SyntaxGate;
import com.acme.harness.state.RequirementState;
import com.acme.harness.state.StateFile;
import com.acme.harness.state.StateMachine;
import com.acme.harness.state.StateStore;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** 反馈闭环：评测不达标 → 自动回退返工（重跑编码/测试/评测）→ 达标则 COMPLETED；反复不过 → 达上限中止。 */
class FeedbackLoopTest {

    private final StateMachine sm = new StateMachine();
    private final StateStore store = new StateStore();
    private final Workflow workflow = new DefaultWorkflow();
    private final List<Gate> gates = List.of(new ReviewGate(), new SyntaxGate(), new EvalGate());

    private record FakeAgent(String n, Map<String, String> out) implements Agent {
        public AgentResult run(AgentContext ctx) { return new AgentResult(true, List.of(), out, n + " done"); }
        public String name() { return n; }
    }

    /** 评测桩：前 failTimes 次判不达标，之后达标。 */
    private static final class EvalStub implements Agent {
        private final int failTimes;
        private final AtomicInteger calls = new AtomicInteger();
        EvalStub(int failTimes) { this.failTimes = failTimes; }
        public AgentResult run(AgentContext ctx) {
            boolean pass = calls.incrementAndGet() > failTimes;
            return new AgentResult(true, List.of(), Map.of("verdict", pass ? "pass" : "fail"),
                    "eval " + (pass ? "pass" : "fail"));
        }
        public String name() { return "eval-agent"; }
    }

    private List<Agent> agents(Agent evalAgent) {
        return List.of(
                new FakeAgent("clarify-agent", Map.of()), new FakeAgent("design-agent", Map.of()),
                new FakeAgent("split-agent", Map.of()),   new FakeAgent("coding-agent", Map.of()),
                new FakeAgent("test-agent", Map.of()),    evalAgent,
                new FakeAgent("deploy-agent", Map.of()));
    }

    private Orchestrator orch(Agent evalAgent) {
        return new Orchestrator(sm, store, workflow, (c, s) -> true, agents(evalAgent), gates);
    }

    private AgentContext ctx(Path dir) { return new AgentContext(dir, dir, dir, null, ComplexityLevel.L3); }

    @Test void evalFailsOnce_thenReworkSucceeds(@TempDir Path dir) throws IOException {
        store.save(dir, new StateFile("000", "示例", "L3", RequirementState.REQUIREMENT_RECEIVED));
        var outcome = orch(new EvalStub(1)).drive(ctx(dir));   // 首次评测不过

        assertEquals(DriveOutcome.Status.COMPLETED, outcome.status());   // 返工一次后达标
        StateFile s = store.load(dir);
        assertEquals(RequirementState.COMPLETED, s.current);
        assertEquals(1, s.retryCount);                                   // 恰好返工 1 次
    }

    @Test void evalAlwaysFails_abortsAtCap(@TempDir Path dir) throws IOException {
        store.save(dir, new StateFile("000", "示例", "L3", RequirementState.REQUIREMENT_RECEIVED));
        var outcome = orch(new EvalStub(Integer.MAX_VALUE)).drive(ctx(dir));   // 永远不过

        assertEquals(DriveOutcome.Status.ABORTED, outcome.status());     // 达返工上限 → 中止
        assertEquals(Orchestrator.MAX_REWORK, store.load(dir).retryCount); // 返工 MAX_REWORK 次后中止
    }
}
