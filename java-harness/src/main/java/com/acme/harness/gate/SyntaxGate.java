package com.acme.harness.gate;

import com.acme.harness.agent.AgentContext;
import com.acme.harness.agent.AgentResult;
import org.springframework.stereotype.Component;

/**
 * 机器可自动判定的门禁（如语法/lint/结构）：无需人工，直接依据上游结果放行或拦截。
 */
@Component
public class SyntaxGate implements Gate {

    @Override
    public GateResult check(AgentContext ctx, AgentResult upstream) {
        return upstream.ok() ? GateResult.pass() : GateResult.fail(upstream.findings());
    }

    @Override public String name() { return "syntax-gate"; }
}
