package com.acme.harness.orchestrator;

import com.acme.harness.agent.AgentContext.ComplexityLevel;
import com.acme.harness.state.RequirementState;
import java.util.Optional;

/** 定义流程有哪些阶段、按什么顺序（Orchestration 支柱的单一事实来源）。 */
public interface Workflow {

    /** 从某检查点出发的下一阶段；无则表示流程终止或该状态无对应阶段。 */
    Optional<Stage> stageFrom(RequirementState checkpoint, ComplexityLevel level);

    /** 某 in-progress 状态所属阶段的起始检查点（崩溃恢复用：退回检查点重跑该阶段）。 */
    Optional<RequirementState> checkpointOf(RequirementState inProgress);
}
