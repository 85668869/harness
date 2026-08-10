package com.acme.harness.state;

import java.time.Instant;

/**
 * 状态流转校验与记录。advance 校验合法性；rollback 是故障恢复的专门通道。
 * 域类不绑框架注解；作为 Spring bean 在 config 层注册（@Bean）。
 */
public class StateMachine {

    public record Transition(RequirementState from, RequirementState to,
                             Instant at, String reason, String by) {}

    /** 正常前进：非法流转抛异常（红线：流程不可乱跳）。 */
    public Transition advance(RequirementState from, RequirementState to, String reason, String by) {
        if (!from.allowedNext().contains(to)) {
            throw new IllegalStateException("非法流转: " + from + " → " + to);
        }
        return new Transition(from, to, Instant.now(), reason, by);
    }

    /** 故障回退：退到一个更早的稳定存档点（不校验 allowedNext）。 */
    public Transition rollback(RequirementState from, RequirementState stablePoint, String reason) {
        return new Transition(from, stablePoint, Instant.now(), "ROLLBACK: " + reason, "RecoveryService");
    }
}
