package com.acme.harness.config;

import com.acme.harness.llm.AnthropicLlmClient;
import com.acme.harness.llm.DisabledLlmClient;
import com.acme.harness.llm.LlmClient;
import com.acme.harness.llm.OpenAiCompatLlmClient;
import com.acme.harness.orchestrator.ApprovalPort;
import com.acme.harness.state.StateMachine;
import com.acme.harness.state.StateStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** 把无框架注解的域类注册为 bean；提供默认 ApprovalPort（生产替换为 IM 回调实现）。 */
@Configuration
public class HarnessConfig {

    private static final Logger log = LoggerFactory.getLogger(HarnessConfig.class);

    @Bean public StateMachine stateMachine() { return new StateMachine(); }

    @Bean public StateStore stateStore() { return new StateStore(); }

    @Bean public com.acme.harness.retrieval.Redactor redactor() { return new com.acme.harness.retrieval.Redactor(); }

    /**
     * 评测器选择：
     *   EVALUATOR=exec → 执行型评测（跑 EVAL_CMD，默认 `mvn -q test`，无需 key）
     *   否则           → 安全默认（判未达标，提示接入 LLM-judge/执行型）
     */
    @Bean
    public com.acme.harness.eval.Evaluator evaluator(com.acme.harness.llm.LlmClient llm) {
        String mode = env("EVALUATOR", "").toLowerCase();
        if ("exec".equals(mode)) {
            String cmd = env("EVAL_CMD", "mvn -q test");
            log.info("Evaluator=执行型评测: {}", cmd);
            return new com.acme.harness.eval.ExecutionEvaluator(
                    com.acme.harness.eval.ExecutionEvaluator.processRunner(),
                    java.util.List.of(cmd.split("\\s+")));
        }
        if ("llm".equals(mode)) {
            log.info("Evaluator=LLM-judge（DeepSeek/Anthropic 等，主观评测）");
            return new com.acme.harness.eval.LlmJudgeEvaluator(llm);
        }
        return ctx -> {
            log.warn("未接线 Evaluator：默认判未达标，需 EVALUATOR=exec|llm");
            return new com.acme.harness.eval.Verdict(false, 0.0, "评测器未接线");
        };
    }

    /** 默认安全实现：无人接线时一律不批准（阻断，避免误放行）。生产接 IM 卡片。 */
    @Bean
    public ApprovalPort approvalPort() {
        return (ctx, stage) -> {
            log.warn("未接线 ApprovalPort：阶段 [{}] 默认拒绝，等待接入 IM 人工确认", stage.agent());
            return false;
        };
    }

    /**
     * 按 LLM_PROVIDER 选择模型后端——"换模型 = 改配置"。
     *   anthropic          → ANTHROPIC_API_KEY / ANTHROPIC_BASE_URL / ANTHROPIC_MODEL
     *   deepseek | openai  → LLM_API_KEY / LLM_BASE_URL / LLM_MODEL（OpenAI 兼容端点）
     * 未配置或缺 key → 占位实现（被调用即报错，contextLoads 不受影响）。
     * 向后兼容：未设 LLM_PROVIDER 但设了 ANTHROPIC_API_KEY，按 anthropic 处理。
     */
    @Bean
    public LlmClient llmClient() {
        String provider = env("LLM_PROVIDER", "").trim().toLowerCase();
        if (provider.isEmpty() && notBlank(System.getenv("ANTHROPIC_API_KEY"))) provider = "anthropic";

        switch (provider) {
            case "anthropic" -> {
                String key = System.getenv("ANTHROPIC_API_KEY");
                if (isBlank(key)) return disabled("anthropic");
                String base = env("ANTHROPIC_BASE_URL", "https://api.anthropic.com");
                String model = env("ANTHROPIC_MODEL", "claude-sonnet-4-5");
                log.info("LlmClient=Anthropic model={}", model);
                return new AnthropicLlmClient(key, base, model, 4096);
            }
            case "deepseek", "openai" -> {
                String key = System.getenv("LLM_API_KEY");
                if (isBlank(key)) return disabled(provider);
                String base = env("LLM_BASE_URL", provider.equals("deepseek") ? "https://api.deepseek.com" : "");
                String model = env("LLM_MODEL", provider.equals("deepseek") ? "deepseek-chat" : "");
                if (isBlank(base) || isBlank(model)) {
                    log.warn("provider={} 需设 LLM_BASE_URL 与 LLM_MODEL → 占位", provider);
                    return new DisabledLlmClient();
                }
                log.info("LlmClient=OpenAI兼容 provider={} base={} model={}", provider, base, model);
                return new OpenAiCompatLlmClient(key, base, model, 4096);
            }
            default -> {
                log.warn("未配置 LLM_PROVIDER/凭证：LlmClient 占位，方案/评测 Agent 暂不可真调");
                return new DisabledLlmClient();
            }
        }
    }

    private LlmClient disabled(String provider) {
        log.warn("provider={} 缺少 API key → LlmClient 占位", provider);
        return new DisabledLlmClient();
    }

    private static String env(String name, String def) {
        String v = System.getenv(name);
        return (v == null || v.isBlank()) ? def : v;
    }
    private static boolean isBlank(String s) { return s == null || s.isBlank(); }
    private static boolean notBlank(String s) { return !isBlank(s); }
}
