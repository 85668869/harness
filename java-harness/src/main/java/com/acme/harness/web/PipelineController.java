package com.acme.harness.web;

import com.acme.harness.agent.AgentContext;
import com.acme.harness.agent.AgentContext.ComplexityLevel;
import com.acme.harness.agent.AgentResult;
import com.acme.harness.agent.DesignAgent;
import com.acme.harness.llm.LlmClient;
import com.acme.harness.llm.OpenAiCompatLlmClient;
import com.acme.harness.retrieval.CodeRetriever;
import com.acme.harness.retrieval.Redactor;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.springframework.web.bind.annotation.*;

/**
 * REST 层：把流水线的真实 Agent 暴露给前端（app.html）。
 * 所有生成走注入的 LlmClient（由 LLM_PROVIDER/LLM_API_KEY 决定真调哪个模型）。
 */
@RestController
@RequestMapping("/api")
@CrossOrigin
public class PipelineController {

    private final LlmClient llm;
    private final ObjectMapper om = new ObjectMapper();

    public PipelineController(LlmClient llm) {
        this.llm = llm;
    }

    @GetMapping("/health")
    public Map<String, Object> health() {
        String tok = System.getenv("API_TOKEN");
        boolean authRequired = tok != null && !tok.isBlank();
        String provider = env("LLM_PROVIDER", "deepseek");
        String model = env("LLM_MODEL", "anthropic".equals(provider) ? env("ANTHROPIC_MODEL", "") : "deepseek-chat");
        return Map.of("ok", true, "llm", llm.getClass().getSimpleName(), "authRequired", authRequired,
                "defaultProvider", provider, "defaultModel", model);
    }

    /**
     * 解析本次请求要用的 LLM：body.llm = {baseUrl, model, apiKey} 三者齐全 → 用该临时 client（前端可选其他模型/自带 key）；
     * 否则回退服务器默认（LLM_PROVIDER/LLM_API_KEY 装配的 bean）。api key 不落日志、不入镜像。
     */
    @SuppressWarnings("unchecked")
    private LlmClient resolve(Map<String, Object> body) {
        Object o = body.get("llm");
        if (o instanceof Map<?, ?> m) {
            String key = str(m.get("apiKey")), base = str(m.get("baseUrl")), model = str(m.get("model"));
            if (!key.isBlank() && !base.isBlank() && !model.isBlank()) {
                return new OpenAiCompatLlmClient(key, base, model, 4096);
            }
        }
        return llm;
    }

    /** 上传 PRD → 真生成技术方案（DesignAgent）。feedback 非空表示驳回后带反馈重跑本阶段。 */
    @PostMapping("/design")
    public Map<String, Object> design(@RequestBody Map<String, Object> body) throws IOException {
        String prd = str(body.get("prd"));
        String feedback = str(body.get("feedback"));
        Path dir = Files.createTempDirectory("req-");
        Files.writeString(dir.resolve("spec.md"),
                prd + (feedback.isBlank() ? "" : "\n\n## 评审反馈（本轮需修正）\n" + feedback));
        var agent = new DesignAgent(resolve(body), new CodeRetriever(new Redactor()));
        var ctx = new AgentContext(dir, dir, dir.resolve("_no_constitution_"), null, ComplexityLevel.L3);
        AgentResult r = agent.run(ctx);
        String plan = Files.exists(dir.resolve("plan.md")) ? Files.readString(dir.resolve("plan.md")) : r.summary();
        return Map.of("ok", r.ok(), "plan", plan);
    }

    /** 方案通过 → 真生成代码（直接经 LlmClient；此 MVP 不含测试闸，代码交人工/后续测试审核）。 */
    @PostMapping("/code")
    public Map<String, Object> code(@RequestBody Map<String, Object> body) {
        String design = str(body.get("design"));
        String feedback = str(body.get("feedback"));
        String sys = """
            你是编码 Agent。根据技术方案产出可运行的实现代码。
            用 `// FILE: 相对路径` 注释分隔多文件；只输出代码，不要多余解释。遵守方案里的接口/字段/约束。
            """;
        String out = resolve(body).complete(sys, "技术方案：\n" + design
                + (feedback.isBlank() ? "" : "\n\n审核反馈（需修正）：\n" + feedback));
        return Map.of("ok", true, "code", out);
    }

    /** 测试/评测阶段：LLM-judge 判产出是否满足需求。 */
    @PostMapping("/eval")
    public Map<String, Object> eval(@RequestBody Map<String, Object> body) {
        String prd = str(body.get("prd"));
        String artifact = str(body.get("artifact"));
        String sys = """
            你是独立评测裁判，未参与实现。判断产出是否满足需求与验收点。
            只输出 JSON：{"passed": true|false, "score": 0.0~1.0, "reason": "一句话理由"}
            """;
        String reply = resolve(body).complete(sys, "需求：\n" + prd + "\n\n产出：\n" + artifact + "\n\n请判定。");
        try {
            int i = reply.indexOf('{'), j = reply.lastIndexOf('}');
            if (i >= 0 && j > i) {
                JsonNode n = om.readTree(reply.substring(i, j + 1));
                return Map.of("passed", n.path("passed").asBoolean(false),
                        "score", n.path("score").asDouble(0.0),
                        "reason", n.path("reason").asText(""));
            }
        } catch (Exception ignore) { /* fallthrough */ }
        return Map.of("passed", false, "score", 0.0, "reason", "无法解析评测输出");
    }

    private static String str(Object o) { return o == null ? "" : o.toString(); }

    private static String env(String name, String def) {
        String v = System.getenv(name);
        return (v == null || v.isBlank()) ? def : v;
    }
}
