package com.acme.harness.gate;

import com.acme.harness.agent.AgentContext;
import com.acme.harness.agent.AgentResult;
import java.util.List;

/**
 * 门禁接口。Identity 管准入（前置约束），Gate 管验收（事后验证）。
 * humanRequired=true 时协调者转交 ApprovalPort 做人工确认。
 */
public interface Gate {

    GateResult check(AgentContext ctx, AgentResult upstream);

    /** 逻辑名，Workflow 用它引用本 Gate（如 "review-gate"）。 */
    String name();

    record GateResult(boolean passed, boolean humanRequired, List<AgentResult.Finding> findings) {
        public static GateResult pass()       { return new GateResult(true, false, List.of()); }
        public static GateResult awaitHuman()  { return new GateResult(false, true, List.of()); }
        public static GateResult fail(List<AgentResult.Finding> f) { return new GateResult(false, false, f); }
    }
}
