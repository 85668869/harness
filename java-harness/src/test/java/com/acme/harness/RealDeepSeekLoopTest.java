package com.acme.harness;

import static org.junit.jupiter.api.Assertions.*;

import com.acme.harness.agent.AgentContext;
import com.acme.harness.agent.AgentContext.ComplexityLevel;
import com.acme.harness.agent.AgentResult;
import com.acme.harness.agent.LlmCodingAgent;
import com.acme.harness.eval.ExecutionEvaluator;
import com.acme.harness.eval.LlmJudgeEvaluator;
import com.acme.harness.eval.Verdict;
import com.acme.harness.llm.OpenAiCompatLlmClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

/**
 * 真闭环（全 DeepSeek）：残缺实现 → LLM-judge 判不达标 → DeepSeek 编码返工 → LLM-judge 判达标。
 * 证明"真评测 + 回退返工 + 再评测"用真实模型成立（引擎的循环机制此前已用桩验证，见 FeedbackLoopTest）。
 */
@EnabledIfEnvironmentVariable(named = "LLM_API_KEY", matches = ".+")
class RealDeepSeekLoopTest {

    @Test
    void judgeFails_thenReworkPasses(@TempDir Path repo) throws Exception {
        String key = System.getenv("LLM_API_KEY");
        String base = System.getenv().getOrDefault("LLM_BASE_URL", "https://api.deepseek.com");
        String model = System.getenv().getOrDefault("LLM_MODEL", "deepseek-chat");
        var llm = new OpenAiCompatLlmClient(key, base, model, 4096);

        // 准备任务 + 验收 + 一份"残缺实现"（缺 csvRow、format 未按 6 位小数）
        Files.writeString(repo.resolve("story.md"),
                "实现默认包类 MoneyFormatter（src/MoneyFormatter.java）：\n" +
                "- static String format(java.math.BigDecimal): DECIMAL(22,6)，6 位小数 HALF_EVEN\n" +
                "- static String csvRow(String, java.math.BigDecimal, String): orderNo+\",\"+format+\",\"+status");
        Files.createDirectories(repo.resolve("verify"));
        Files.writeString(repo.resolve("verify/Verify.java"),
                "import java.math.BigDecimal;\npublic class Verify{public static void main(String[] a){\n" +
                "  if(!MoneyFormatter.format(new BigDecimal(\"12.5\")).equals(\"12.500000\"))System.exit(1);\n" +
                "  if(!MoneyFormatter.csvRow(\"NO1\",new BigDecimal(\"12.5\"),\"paid\").equals(\"NO1,12.500000,paid\"))System.exit(1);\n" +
                "  System.out.println(\"OK\");}}\n");
        Files.createDirectories(repo.resolve("src"));
        Files.writeString(repo.resolve("src/MoneyFormatter.java"),
                "public class MoneyFormatter{ public static String format(java.math.BigDecimal a){ return a.toString(); } }\n"); // 残缺：无 csvRow、未 6 位

        var ctx = new AgentContext(repo, repo, Path.of("..", ".harness", "constitution.md"),
                repo.resolve("story.md"), ComplexityLevel.L2);
        var judge = new LlmJudgeEvaluator(llm);

        // 1) 真评测：应判不达标
        Verdict v1 = judge.evaluate(ctx);
        System.out.println("== 评测①（残缺实现）: passed=" + v1.passed() + " score=" + v1.score() + " reason=" + v1.reason());
        assertFalse(v1.passed(), "残缺实现应判不达标");

        // 2) 回退返工：DeepSeek 编码底座重写并通过 javac+Verify
        var testCmd = List.of("bash", "-c", "javac -d out src/*.java verify/Verify.java && java -cp out Verify");
        var coder = new LlmCodingAgent(llm, ExecutionEvaluator.processRunner(), testCmd, 1);
        AgentResult code = coder.run(ctx);
        System.out.println("== 返工编码: " + code.summary());
        assertTrue(code.ok(), code.summary());

        // 3) 再真评测：应判达标
        Verdict v2 = judge.evaluate(ctx);
        System.out.println("== 评测②（返工后）: passed=" + v2.passed() + " score=" + v2.score() + " reason=" + v2.reason());
        assertTrue(v2.passed(), "返工后应判达标");
    }
}
