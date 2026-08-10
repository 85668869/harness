package com.acme.harness;

import static org.junit.jupiter.api.Assertions.*;

import com.acme.harness.agent.Agent;
import com.acme.harness.agent.AgentContext;
import com.acme.harness.agent.AgentContext.ComplexityLevel;
import com.acme.harness.agent.AgentResult;
import com.acme.harness.agent.DesignAgent;
import com.acme.harness.agent.EvalAgent;
import com.acme.harness.agent.LlmCodingAgent;
import com.acme.harness.eval.ExecutionEvaluator;
import com.acme.harness.eval.LlmJudgeEvaluator;
import com.acme.harness.gate.EvalGate;
import com.acme.harness.gate.Gate;
import com.acme.harness.gate.ReviewGate;
import com.acme.harness.gate.SyntaxGate;
import com.acme.harness.llm.OpenAiCompatLlmClient;
import com.acme.harness.orchestrator.DefaultWorkflow;
import com.acme.harness.orchestrator.DriveOutcome;
import com.acme.harness.orchestrator.Orchestrator;
import com.acme.harness.retrieval.CodeRetriever;
import com.acme.harness.retrieval.Redactor;
import com.acme.harness.state.RequirementState;
import com.acme.harness.state.StateFile;
import com.acme.harness.state.StateMachine;
import com.acme.harness.state.StateStore;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

/**
 * 整机验证：一次真实 Orchestrator.drive()，用真实 DeepSeek 的方案/编码/评测 Agent，
 * 跑在真实状态机 + 门禁 + 反馈闭环上，从 CLARIFIED 到 COMPLETED。
 * 非 LLM 阶段（split/test/deploy/clarify）用 pass-through 桩；人工门禁自动批准（模拟用户点通过）。
 * state.data 落到 requirements/005-真实端到端，看板可读。
 */
@EnabledIfEnvironmentVariable(named = "LLM_API_KEY", matches = ".+")
class RealPipelineTest {

    private record Passthrough(String n) implements Agent {
        public AgentResult run(AgentContext ctx) { return AgentResult.ok(n + " 通过（pass-through）", Map.of()); }
        public String name() { return n; }
    }

    @Test
    void fullDriveWithRealDeepSeek() throws Exception {
        String key = System.getenv("LLM_API_KEY");
        String base = System.getenv().getOrDefault("LLM_BASE_URL", "https://api.deepseek.com");
        String model = System.getenv().getOrDefault("LLM_MODEL", "deepseek-chat");
        var llm = new OpenAiCompatLlmClient(key, base, model, 4096);

        Path dir = Path.of("..", "requirements", "005-真实端到端");
        cleanGenerated(dir);

        var testCmd = List.of("bash", "-c", "javac -d out src/*.java verify/Verify.java && java -cp out Verify");
        List<Agent> agents = List.of(
                new Passthrough("clarify-agent"),
                new DesignAgent(llm, new CodeRetriever(new Redactor())),
                new Passthrough("split-agent"),
                new LlmCodingAgent(llm, ExecutionEvaluator.processRunner(), testCmd, 1),
                new Passthrough("test-agent"),
                new EvalAgent(new LlmJudgeEvaluator(llm)),
                new Passthrough("deploy-agent"));
        List<Gate> gates = List.of(new ReviewGate(), new SyntaxGate(), new EvalGate());

        var sm = new StateMachine();
        var store = new StateStore();
        var orch = new Orchestrator(sm, store, new DefaultWorkflow(),
                (c, s) -> true,                       // ApprovalPort：自动批准所有人工门禁
                agents, gates);

        // 从 CLARIFIED 起（spec 已冻结）
        store.save(dir, new StateFile("005", "金额格式化工具·真实端到端", "L3", RequirementState.CLARIFIED));
        var ctx = new AgentContext(dir, dir, Path.of("..", ".harness", "constitution.md"),
                dir.resolve("story.md"), ComplexityLevel.L3);

        DriveOutcome outcome = orch.drive(ctx);

        System.out.println("========== 整机驱动结果: " + outcome.status() + " @ " + outcome.finalState() + " ==========");
        StateFile s = store.load(dir);
        System.out.println("返工次数: " + s.retryCount + "；流转 " + s.transitions.size() + " 次");
        System.out.println("产物: plan.md=" + Files.exists(dir.resolve("plan.md"))
                + "  src/MoneyFormatter.java=" + Files.exists(dir.resolve("src/MoneyFormatter.java")));

        assertEquals(DriveOutcome.Status.COMPLETED, outcome.status(), "整机应走到 COMPLETED");
        assertTrue(Files.exists(dir.resolve("plan.md")), "应产出 plan.md");
        assertTrue(Files.exists(dir.resolve("src/MoneyFormatter.java")), "应产出代码");
    }

    private void cleanGenerated(Path dir) throws Exception {
        for (String p : new String[]{"out", "src", "plan.md", "state.data"}) {
            Path t = dir.resolve(p);
            if (Files.isDirectory(t)) { try (Stream<Path> s = Files.walk(t)) {
                s.sorted((a, b) -> b.getNameCount() - a.getNameCount()).forEach(x -> x.toFile().delete()); } }
            else Files.deleteIfExists(t);
        }
    }
}
