package com.acme.harness.eval;

import com.acme.harness.agent.AgentContext;

/**
 * 效果评测器抽象。生产实现：LLM-as-judge（需 key）或执行型评测（跑真实测试，SWE-bench 式）。
 * 与 LlmClient/EmbeddingRetriever 同理——抽象成接口，换实现=改配置。
 */
@FunctionalInterface
public interface Evaluator {
    Verdict evaluate(AgentContext ctx);
}
