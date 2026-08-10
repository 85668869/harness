package com.acme.harness.eval;

import com.acme.harness.agent.AgentContext;
import com.acme.harness.llm.LlmClient;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

/**
 * LLM-judge 评测器：独立裁判（与实现者分离），读"需求 + 实现"，判是否满足业务意图。
 * 主观维度评测（客观维度用 ExecutionEvaluator）。需 LlmClient（key）。
 */
public class LlmJudgeEvaluator implements Evaluator {

    private static final String SYSTEM = """
        你是独立评测裁判，未参与实现。判断"实现是否满足需求与验收点"。
        严格：任一验收点未满足即 passed=false。只输出 JSON，不要解释、不要 markdown 围栏：
        {"passed": true|false, "score": 0.0~1.0, "reason": "一句话理由"}
        """;

    private final LlmClient llm;
    private final ObjectMapper om = new ObjectMapper();

    public LlmJudgeEvaluator(LlmClient llm) {
        this.llm = llm;
    }

    @Override
    public Verdict evaluate(AgentContext ctx) {
        try {
            String req = ctx.storyFile() != null && Files.exists(ctx.storyFile())
                    ? Files.readString(ctx.storyFile()) : "（无需求文件）";
            String impl = readAll(ctx.targetRepo());
            String reply = llm.complete(SYSTEM, "需求与验收：\n" + req + "\n\n实现：\n" + impl + "\n\n请判定。");
            return parse(reply);
        } catch (IOException e) {
            return new Verdict(false, 0.0, "评测读取失败: " + e.getMessage());
        }
    }

    private Verdict parse(String reply) {
        try {
            int i = reply.indexOf('{'), j = reply.lastIndexOf('}');
            if (i >= 0 && j > i) {
                JsonNode n = om.readTree(reply.substring(i, j + 1));
                return new Verdict(n.path("passed").asBoolean(false),
                        n.path("score").asDouble(0.0), n.path("reason").asText(""));
            }
        } catch (Exception ignore) { /* 落到兜底 */ }
        return new Verdict(false, 0.0, "无法解析裁判输出");
    }

    /** 读取 src/ 与 verify/ 下源码作为"实现+验收"上下文。 */
    private String readAll(Path repo) throws IOException {
        StringBuilder sb = new StringBuilder();
        for (String dir : new String[]{"src", "verify"}) {
            Path d = repo.resolve(dir);
            if (!Files.isDirectory(d)) continue;
            try (Stream<Path> s = Files.walk(d)) {
                for (Path p : (Iterable<Path>) s.filter(Files::isRegularFile)::iterator) {
                    sb.append("// ").append(repo.relativize(p)).append('\n')
                      .append(Files.readString(p)).append("\n\n");
                }
            }
        }
        return sb.length() == 0 ? "（无实现）" : sb.toString();
    }
}
