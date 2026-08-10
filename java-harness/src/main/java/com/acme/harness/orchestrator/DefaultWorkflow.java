package com.acme.harness.orchestrator;

import static com.acme.harness.state.RequirementState.*;

import com.acme.harness.agent.AgentContext.ComplexityLevel;
import com.acme.harness.state.RequirementState;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * 数据研发全链路（L3）默认流程。每阶段两跳：检查点 → in-progress → 检查点。
 * 人工门禁走 review-gate，机器可自动的走 syntax-gate。
 * （L0/L1 可在 stageFrom 里按 level 跳过设计/拆解阶段——此处留作扩展点。）
 */
@Component
public class DefaultWorkflow implements Workflow {

    private static final Map<RequirementState, Stage> STAGES = Map.of(
        REQUIREMENT_RECEIVED, new Stage(REQUIREMENT_RECEIVED, CLARIFYING,      "clarify-agent", "review-gate", CLARIFIED,            REQUIREMENT_RECEIVED),
        CLARIFIED,            new Stage(CLARIFIED,            DESIGNING,       "design-agent",  "review-gate", DESIGN_REVIEW_PASSED, CLARIFIED),
        DESIGN_REVIEW_PASSED, new Stage(DESIGN_REVIEW_PASSED, TASK_SPLITTING,  "split-agent",   "syntax-gate", STORY_READY,          DESIGN_REVIEW_PASSED),
        STORY_READY,          new Stage(STORY_READY,          CODING,          "coding-agent",  "syntax-gate", CODE_REVIEW_PASSED,   STORY_READY),
        CODE_REVIEW_PASSED,   new Stage(CODE_REVIEW_PASSED,   TESTING,         "test-agent",    "review-gate", TEST_PASSED,          CODE_REVIEW_PASSED),
        TEST_PASSED,          new Stage(TEST_PASSED,          EVALUATING,      "eval-agent",    "eval-gate",   EVAL_PASSED,          STORY_READY),
        EVAL_PASSED,          new Stage(EVAL_PASSED,          DEPLOYING,       "deploy-agent",  "review-gate", COMPLETED,            EVAL_PASSED)
    );

    private static final Map<RequirementState, RequirementState> CHECKPOINT_OF = Map.of(
        CLARIFYING, REQUIREMENT_RECEIVED,
        DESIGNING, CLARIFIED,
        TASK_SPLITTING, DESIGN_REVIEW_PASSED,
        CODING, STORY_READY,
        TESTING, CODE_REVIEW_PASSED,
        EVALUATING, TEST_PASSED,
        DEPLOYING, EVAL_PASSED
    );

    @Override
    public Optional<Stage> stageFrom(RequirementState checkpoint, ComplexityLevel level) {
        return Optional.ofNullable(STAGES.get(checkpoint));
    }

    @Override
    public Optional<RequirementState> checkpointOf(RequirementState inProgress) {
        return Optional.ofNullable(CHECKPOINT_OF.get(inProgress));
    }
}
