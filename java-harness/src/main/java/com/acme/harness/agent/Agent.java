package com.acme.harness.agent;

/**
 * 统一 Agent 接口。文件驱动：输入只给路径（AgentContext），产出写文件。
 * 每个 Agent 能力"薄"，只关注自己领域。流程编排（谁在何时被调）由 Workflow 决定，不在此耦合。
 */
public interface Agent {

    AgentResult run(AgentContext ctx);

    /** 逻辑名，Workflow 用它引用本 Agent（如 "coding-agent"）。 */
    String name();
}
