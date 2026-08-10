package com.acme.harness;

import static org.junit.jupiter.api.Assertions.*;

import com.acme.harness.agent.AgentContext;
import com.acme.harness.agent.AgentContext.ComplexityLevel;
import com.acme.harness.agent.AgentResult;
import com.acme.harness.agent.DesignAgent;
import com.acme.harness.llm.OpenAiCompatLlmClient;
import com.acme.harness.retrieval.CodeRetriever;
import com.acme.harness.retrieval.Redactor;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

/**
 * 真·端到端：用 DeepSeek（OpenAI 兼容）驱动 DesignAgent，读冻结 spec + 检索现有代码 → 真生成 plan.md。
 * 仅在设置了 LLM_API_KEY 时运行（平时跳过），保证常规 mvn test 不受影响、不需网络/key。
 */
@EnabledIfEnvironmentVariable(named = "LLM_API_KEY", matches = ".+")
class RealDeepSeekTest {

    @Test
    void deepseekGeneratesRealPlan() throws Exception {
        String key = System.getenv("LLM_API_KEY");
        String base = System.getenv().getOrDefault("LLM_BASE_URL", "https://api.deepseek.com");
        String model = System.getenv().getOrDefault("LLM_MODEL", "deepseek-chat");

        var llm = new OpenAiCompatLlmClient(key, base, model, 4096);
        var agent = new DesignAgent(llm, new CodeRetriever(new Redactor()));

        Path reqDir = Path.of("..", "requirements", "000-示例需求");
        var ctx = new AgentContext(
                reqDir,
                Path.of("..", "demo-codebase-java"),          // 检索真实现有代码（OrderExportService 等）
                Path.of("..", ".harness", "constitution.md"),
                null,
                ComplexityLevel.L3);

        AgentResult r = agent.run(ctx);
        assertTrue(r.ok(), r.summary());

        String plan = Files.readString(reqDir.resolve("plan.md"));
        assertFalse(plan.isBlank(), "plan.md 不应为空");
        System.out.println("========== DeepSeek 生成的 plan.md（前 800 字） ==========");
        System.out.println(plan.substring(0, Math.min(800, plan.length())));
        System.out.println("========== 全文长度: " + plan.length() + " 字 ==========");
    }
}
