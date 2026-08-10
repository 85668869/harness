package com.acme.harness.agent;

import com.acme.harness.eval.ExecutionEvaluator.CommandRunner;
import com.acme.harness.eval.ExecutionEvaluator.Result;
import com.acme.harness.llm.LlmClient;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * 基于 LlmClient 的编码 Agent（DeepSeek 等）——不依赖 Claude Code。
 * 流程：读任务 + 验收测试 → 模型产出代码 → 写文件 → 跑测试；失败带报错重试一次（红线：测试没过不算完成）。
 * 语言无关：测试命令由构造注入。
 */
public class LlmCodingAgent implements Agent {

    private static final String SYSTEM = """
        你是编码 Agent。根据任务与验收测试，产出能通过测试的代码。
        只输出文件块，每个文件严格用如下格式（不要 markdown 围栏、不要解释）：
        <<<FILE 相对路径>>>
        <完整文件内容>
        <<<END>>>
        约束：默认包（无 package 声明），仅用 JDK 标准库。
        """;

    private static final Pattern BLOCK =
        Pattern.compile("<<<FILE\\s+(.+?)>>>\\r?\\n(.*?)<<<END>>>", Pattern.DOTALL);

    private final LlmClient llm;
    private final CommandRunner runner;
    private final List<String> testCommand;
    private final int maxRepairs;

    public LlmCodingAgent(LlmClient llm, CommandRunner runner, List<String> testCommand, int maxRepairs) {
        this.llm = llm;
        this.runner = runner;
        this.testCommand = testCommand;
        this.maxRepairs = maxRepairs;
    }

    @Override
    public AgentResult run(AgentContext ctx) {
        try {
            Path repo = ctx.targetRepo();
            String story = ctx.storyFile() != null ? Files.readString(ctx.storyFile()) : "";
            String acceptance = readAcceptance(repo);

            String userPrompt = "任务：\n" + story + "\n\n验收测试（你的代码必须让它通过）：\n" + acceptance;
            String failure = null;
            int attempt = 0;

            while (true) {
                String prompt = failure == null ? userPrompt
                        : userPrompt + "\n\n上次测试失败，请修正后重新输出全部文件：\n" + failure;
                String reply = llm.complete(SYSTEM, prompt);
                int written = writeFiles(repo, reply);
                if (written == 0) {
                    return new AgentResult(false, List.of(), Map.of(), "模型未按格式产出文件块");
                }
                Result r = runner.run(repo, testCommand);
                if (r.exitCode() == 0) {
                    return AgentResult.ok("编码完成，测试通过（第 " + (attempt + 1) + " 次尝试，写 " + written + " 文件）",
                            Map.of("attempts", String.valueOf(attempt + 1)));
                }
                if (attempt++ >= maxRepairs) {
                    return new AgentResult(false, List.of(), Map.of(),
                            "测试未通过，已达重试上限（attempt=" + attempt + "）");
                }
                failure = tail(r.stdout(), 1500);
            }
        } catch (IOException e) {
            return new AgentResult(false, List.of(), Map.of(), "编码异常: " + e.getMessage());
        }
    }

    private String readAcceptance(Path repo) throws IOException {
        Path verify = repo.resolve("verify");
        if (!Files.isDirectory(verify)) return "（无验收测试目录）";
        StringBuilder sb = new StringBuilder();
        try (Stream<Path> s = Files.walk(verify)) {
            for (Path p : (Iterable<Path>) s.filter(Files::isRegularFile)::iterator) {
                sb.append("// ").append(repo.relativize(p)).append('\n')
                  .append(Files.readString(p)).append("\n\n");
            }
        }
        return sb.toString();
    }

    private int writeFiles(Path repo, String reply) throws IOException {
        Matcher m = BLOCK.matcher(reply);
        int n = 0;
        while (m.find()) {
            Path target = repo.resolve(m.group(1).trim()).normalize();
            if (!target.startsWith(repo.normalize())) continue;   // 防路径逃逸
            Files.createDirectories(target.getParent());
            Files.writeString(target, m.group(2));
            n++;
        }
        return n;
    }

    private static String tail(String s, int n) {
        return s == null ? "" : (s.length() <= n ? s : s.substring(s.length() - n));
    }

    @Override public String name() { return "coding-agent"; }
}
