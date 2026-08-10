package com.acme.harness.llm;

/** LLM 调用抽象。DesignAgent/EvalAgent 依赖它；生产接 Anthropic，测试注入确定性桩。 */
public interface LlmClient {
    /** 给系统提示 + 用户提示，返回模型文本输出。 */
    String complete(String system, String user);
}
