package com.acme.harness.eval;

import static org.junit.jupiter.api.Assertions.*;

import com.acme.harness.agent.AgentContext;
import com.acme.harness.agent.AgentContext.ComplexityLevel;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 执行型评测器测试：用真实子进程（bash -c）产出 Surefire 式输出并解析——真跑，不需 key/Maven。
 */
class ExecutionEvaluatorTest {

    private AgentContext ctx(Path dir) {
        return new AgentContext(dir, dir, dir, null, ComplexityLevel.L3);
    }

    private static List<String> bash(String script) {
        return List.of("/bin/bash", "-c", script);
    }

    @Test void realProcess_allPass_isVerdictPass(@TempDir Path dir) {
        var evaluator = new ExecutionEvaluator(
                ExecutionEvaluator.processRunner(),
                bash("echo 'Tests run: 5, Failures: 0, Errors: 0'; exit 0"));
        Verdict v = evaluator.evaluate(ctx(dir));

        assertTrue(v.passed());
        assertEquals(1.0, v.score(), 1e-9);
    }

    @Test void realProcess_withFailures_isVerdictFail(@TempDir Path dir) {
        var evaluator = new ExecutionEvaluator(
                ExecutionEvaluator.processRunner(),
                bash("echo 'Tests run: 5, Failures: 2, Errors: 0'; exit 1"));
        Verdict v = evaluator.evaluate(ctx(dir));

        assertFalse(v.passed());
        assertEquals(0.6, v.score(), 1e-9);          // (5-2)/5
    }

    @Test void noSummary_fallsBackToExitCode(@TempDir Path dir) {
        // 无测试摘要时以退出码兜底：注入桩 runner，返回非零退出
        ExecutionEvaluator.CommandRunner fake = (w, c) -> new ExecutionEvaluator.Result(1, "boom, build error");
        Verdict v = new ExecutionEvaluator(fake, List.of("noop")).evaluate(ctx(dir));

        assertFalse(v.passed());
        assertTrue(v.reason().contains("无测试摘要"));
    }
}
