package com.acme.harness.agent;

import java.util.List;
import java.util.Map;

/**
 * Agent 产出。findings 供测试/评测 Agent 归因；summary 写入 state.yaml 的 CP 检查点。
 */
public record AgentResult(
        boolean ok,
        List<Finding> findings,
        Map<String, String> outputs,  // 产出文件路径等
        String summary
) {
    public record Finding(Severity severity, String code, String title, String detail, String handback) {}

    public enum Severity { CRITICAL, HIGH, MEDIUM, LOW, NEEDS_CLARIFICATION }

    public static AgentResult ok(String summary, Map<String, String> outputs) {
        return new AgentResult(true, List.of(), outputs, summary);
    }
}
