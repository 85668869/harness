package com.acme.harness.agent;

import com.acme.harness.eval.Evaluator;
import com.acme.harness.eval.Verdict;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * 评测 Agent：跑评测器得出 verdict，写进产出（verdict/score）。
 * 生成/评估分离：本 Agent 只"出分"（ok=true 表示评测成功执行），达标与否由 EvalGate 依 verdict 判定。
 */
@Component
public class EvalAgent implements Agent {

    private final Evaluator evaluator;

    public EvalAgent(Evaluator evaluator) {
        this.evaluator = evaluator;
    }

    @Override
    public AgentResult run(AgentContext ctx) {
        Verdict v = evaluator.evaluate(ctx);
        Map<String, String> outputs = Map.of(
                "verdict", v.passed() ? "pass" : "fail",
                "score", String.valueOf(v.score()));
        List<AgentResult.Finding> findings = v.passed() ? List.of() : List.of(
                new AgentResult.Finding(AgentResult.Severity.HIGH, "eval", "评测未达标", v.reason(), "回退重做"));
        return new AgentResult(true, findings, outputs,
                "评测完成: " + (v.passed() ? "达标" : "未达标") + " score=" + v.score());
    }

    @Override public String name() { return "eval-agent"; }
}
