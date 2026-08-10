package com.acme.harness.gate;

import com.acme.harness.agent.AgentContext;
import com.acme.harness.agent.AgentResult;
import org.springframework.stereotype.Component;

/**
 * 评审门禁：先自动审计（有 CRITICAL 直接拦），否则转人工确认（阶段切换红线）。
 */
@Component
public class ReviewGate implements Gate {

    @Override
    public GateResult check(AgentContext ctx, AgentResult upstream) {
        boolean hasCritical = upstream.findings().stream()
                .anyMatch(f -> f.severity() == AgentResult.Severity.CRITICAL);
        if (hasCritical) return GateResult.fail(upstream.findings());
        return GateResult.awaitHuman();
    }

    @Override public String name() { return "review-gate"; }
}
