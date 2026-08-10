package com.acme.harness.orchestrator;

import com.acme.harness.state.RequirementState;

/**
 * 一个流程阶段：从 from（检查点）出发，先进入 inProgress（可恢复），跑 agent，过 gate，
 * 成功到 done，失败回退到 rollbackTo。两跳都受状态机 allowedNext 校验。
 */
public record Stage(
        RequirementState from,
        RequirementState inProgress,
        String agent,
        String gate,
        RequirementState done,
        RequirementState rollbackTo) {}
