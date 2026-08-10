package com.acme.harness.orchestrator;

import com.acme.harness.state.RequirementState;

/** 一次 drive 的结果：为何停下 + 停在哪个状态。 */
public record DriveOutcome(Status status, RequirementState finalState) {
    public enum Status {
        COMPLETED,        // 走到终态
        HUMAN_REJECTED,   // 人工门禁被拒 → 已回退（不自动重试）
        AGENT_FAILED,     // Agent 执行失败 → 已回退（终止本次驱动）
        ABORTED           // 质量门禁反复不过、达返工上限 → 中止（必须人介入）
    }
}
