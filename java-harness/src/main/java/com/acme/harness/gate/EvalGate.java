package com.acme.harness.gate;

import com.acme.harness.agent.AgentContext;
import com.acme.harness.agent.AgentResult;
import org.springframework.stereotype.Component;

/**
 * 评测门禁：依据评测 Agent 产出的 verdict 判定放行/打回（非人工）。
 * 打回 → 协调者自动回退返工（反馈闭环）。缺 verdict 视为不达标（安全默认）。
 */
@Component
public class EvalGate implements Gate {

    @Override
    public GateResult check(AgentContext ctx, AgentResult upstream) {
        return "pass".equals(upstream.outputs().get("verdict"))
                ? GateResult.pass()
                : GateResult.fail(upstream.findings());
    }

    @Override public String name() { return "eval-gate"; }
}
