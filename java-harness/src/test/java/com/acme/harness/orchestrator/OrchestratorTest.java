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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** 编排引擎集成测试：真实 Orchestrator/Workflow/StateMachine/StateStore + 桩 Agent/审批。 */
class OrchestratorTest {

    private final StateMachine sm = new StateMachine();
    private final StateStore store = new StateStore();
    private final Workflow workflow = new DefaultWorkflow();
    private final List<Gate> gates = List.of(new ReviewGate(), new SyntaxGate(), new EvalGate());

    /** 桩 Agent：按名字返回成功/失败，可带产出（如 eval 的 verdict）。 */
    private record FakeAgent(String n, boolean ok, Map<String, String> out) implements Agent {
        public AgentResult run(AgentContext ctx) {
            return new AgentResult(ok, List.of(), out, n + (ok ? " done" : " FAILED"));
        }
        public String name() { return n; }
    }

    private List<Agent> agents(boolean codingOk) {
        return List.of(
                new FakeAgent("clarify-agent", true, Map.of()), new FakeAgent("design-agent", true, Map.of()),
                new FakeAgent("split-agent", true, Map.of()),   new FakeAgent("coding-agent", codingOk, Map.of()),
                new FakeAgent("test-agent", true, Map.of()),
                new FakeAgent("eval-agent", true, Map.of("verdict", "pass")),   // 评测达标
                new FakeAgent("deploy-agent", true, Map.of()));
    }

    private AgentContext ctx(Path dir) {
        return new AgentContext(dir, dir, dir, null, ComplexityLevel.L3);
    }

    private void initState(Path dir, RequirementState start) throws IOException {
        store.save(dir, new StateFile("000", "示例", "L3", start));
    }

    private Orchestrator orch(ApprovalPort approvals, boolean codingOk) {
        return new Orchestrator(sm, store, workflow, approvals, agents(codingOk), gates);
    }

    @Test void happyPath_runsToCompleted(@TempDir Path dir) throws IOException {
        initState(dir, RequirementState.REQUIREMENT_RECEIVED);
        // 全部人工门禁自动批准（模拟用户在 IM 里点通过）
        var outcome = orch((c, s) -> true, true).drive(ctx(dir));

        assertEquals(DriveOutcome.Status.COMPLETED, outcome.status());
        assertEquals(RequirementState.COMPLETED, outcome.finalState());
        var loaded = store.load(dir);
        assertEquals(RequirementState.COMPLETED, loaded.current);
        assertEquals(14, loaded.transitions.size());   // 7 阶段 × 2 跳
    }

    @Test void humanRejected_rollsBack(@TempDir Path dir) throws IOException {
        initState(dir, RequirementState.CLARIFIED);     // 从"待方案设计"开始
        var outcome = orch((c, s) -> false, true).drive(ctx(dir)); // 人工拒绝

        assertEquals(DriveOutcome.Status.HUMAN_REJECTED, outcome.status());
        assertEquals(RequirementState.CLARIFIED, store.load(dir).current); // 回退到检查点
    }

    @Test void agentFailure_rollsBack(@TempDir Path dir) throws IOException {
        initState(dir, RequirementState.STORY_READY);   // coding 阶段用 syntax-gate（无人工）
        var outcome = orch((c, s) -> true, false).drive(ctx(dir)); // coding-agent 失败

        assertEquals(DriveOutcome.Status.AGENT_FAILED, outcome.status());
        assertEquals(RequirementState.STORY_READY, store.load(dir).current); // 回退
    }

    @Test void resumesFromInProgress(@TempDir Path dir) throws IOException {
        // 模拟崩溃：状态停在 in-progress(DESIGNING)，恢复后应退回检查点重跑并（批准后）继续
        store.save(dir, new StateFile("000", "示例", "L3", RequirementState.DESIGNING));
        var outcome = orch((c, s) -> true, true).drive(ctx(dir));
        assertEquals(DriveOutcome.Status.COMPLETED, outcome.status());
    }
}
