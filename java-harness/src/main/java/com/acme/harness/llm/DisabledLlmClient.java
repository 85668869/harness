package com.acme.harness.llm;

/** 未配置 API key 时的占位实现：构造无害，一旦被调用则明确报错。 */
public class DisabledLlmClient implements LlmClient {
    @Override
    public String complete(String system, String user) {
        throw new IllegalStateException(
            "LlmClient 未启用：请设置 ANTHROPIC_API_KEY 后使用 AnthropicLlmClient");
    }
}
