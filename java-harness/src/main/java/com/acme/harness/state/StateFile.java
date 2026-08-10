package com.acme.harness.state;

import java.util.ArrayList;
import java.util.List;

/**
 * 需求状态文件的内存模型（对应 state.yaml）。
 * 持有当前状态、流转记录与稳定存档点（供 Recovery 回退）。
 */
public class StateFile {
    public String id;
    public String name;
    public String level;                    // L0–L4
    public RequirementState current;
    public RequirementState lastStablePoint;
    public int retryCount = 0;               // 已发生的返工次数（Recovery 重试上限用）
    public final List<StateMachine.Transition> transitions = new ArrayList<>();

    public StateFile() {}

    public StateFile(String id, String name, String level, RequirementState current) {
        this.id = id;
        this.name = name;
        this.level = level;
        this.current = current;
        this.lastStablePoint = current;
    }

    /** 记录一次流转并更新当前状态。 */
    public void apply(StateMachine.Transition t) {
        transitions.add(t);
        this.current = t.to();
    }
}
