package com.acme.harness.state;

import java.util.Set;

/**
 * 需求状态机（Recovery 支柱）。每个状态声明其合法后继，非法流转直接拒绝。
 */
public enum RequirementState {
    REQUIREMENT_RECEIVED,
    CLARIFYING,
    CLARIFIED,
    DESIGNING,
    DESIGN_REVIEW_PASSED,
    TASK_SPLITTING,
    STORY_READY,
    CODING,
    CODE_REVIEW_PASSED,
    TESTING,
    TEST_PASSED,
    TEST_SKIPPED,
    EVALUATING,
    EVAL_PASSED,
    DEPLOYING,
    COMPLETED;

    /** 合法后继状态。回退（rollback）走 StateMachine 的专门通道，不在此列。 */
    public Set<RequirementState> allowedNext() {
        return switch (this) {
            case REQUIREMENT_RECEIVED  -> Set.of(CLARIFYING);
            case CLARIFYING            -> Set.of(CLARIFIED);
            case CLARIFIED             -> Set.of(DESIGNING, TASK_SPLITTING, CODING); // L2/L1 可跳
            case DESIGNING             -> Set.of(DESIGN_REVIEW_PASSED);
            case DESIGN_REVIEW_PASSED  -> Set.of(TASK_SPLITTING);
            case TASK_SPLITTING        -> Set.of(STORY_READY);
            case STORY_READY           -> Set.of(CODING);
            case CODING                -> Set.of(CODE_REVIEW_PASSED);
            case CODE_REVIEW_PASSED    -> Set.of(TESTING);
            case TESTING               -> Set.of(TEST_PASSED, TEST_SKIPPED);
            case TEST_PASSED, TEST_SKIPPED -> Set.of(EVALUATING);
            case EVALUATING            -> Set.of(EVAL_PASSED);
            case EVAL_PASSED           -> Set.of(DEPLOYING);
            case DEPLOYING             -> Set.of(COMPLETED);
            case COMPLETED             -> Set.of();
        };
    }

    public boolean terminal() {
        return this == COMPLETED;
    }
}
