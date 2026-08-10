package com.acme.harness;

import static org.junit.jupiter.api.Assertions.*;

import com.acme.harness.agent.AgentContext;
import com.acme.harness.agent.AgentContext.ComplexityLevel;
import com.acme.harness.agent.AgentResult;
import com.acme.harness.agent.LlmCodingAgent;
import com.acme.harness.eval.ExecutionEvaluator;
import com.acme.harness.llm.OpenAiCompatLlmClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

/**
 * 真·编码底座：DeepSeek 根据任务+验收测试写代码 → javac 编译 → 跑 Verify → 不过则带报错重试一次。
 * 仅在设置 LLM_API_KEY 时运行。
 */
@EnabledIfEnvironmentVariable(named = "LLM_API_KEY", matches = ".+")
class RealDeepSeekCodingTest {

    @Test
    void deepseekWritesCodeThatPassesTests() throws Exception {
        String key = System.getenv("LLM_API_KEY");
        String base = System.getenv().getOrDefault("LLM_BASE_URL", "https://api.deepseek.com");
        String model = System.getenv().getOrDefault("LLM_MODEL", "deepseek-chat");

        var llm = new OpenAiCompatLlmClient(key, base, model, 4096);
        var testCmd = List.of("bash", "-c", "javac -d out src/*.java verify/Verify.java && java -cp out Verify");
        var agent = new LlmCodingAgent(llm, ExecutionEvaluator.processRunner(), testCmd, 1);

        Path repo = Path.of("..", "coding-target");
        var ctx = new AgentContext(repo, repo, Path.of("..", ".harness", "constitution.md"),
                repo.resolve("story.md"), ComplexityLevel.L2);

        AgentResult r = agent.run(ctx);
        System.out.println("========== 编码结果: " + r.summary() + " ==========");
        Path impl = repo.resolve("src/MoneyFormatter.java");
        if (Files.exists(impl)) {
            System.out.println("---------- DeepSeek 生成的 MoneyFormatter.java ----------");
            System.out.println(Files.readString(impl));
        }
        assertTrue(r.ok(), r.summary());
    }
}
