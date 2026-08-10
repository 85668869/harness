package com.acme.harness.agent;

import com.acme.harness.llm.LlmClient;
import com.acme.harness.retrieval.CodeRetriever;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * 方案设计 Agent：读冻结 spec.md + constitution + 代码库检索（脱敏），经 LlmClient 产出 plan.md。
 * 落地 agents/01：不写代码、只出方案；禁编造；产出写文件（文件驱动）。
 */
@Component
public class DesignAgent implements Agent {

    private static final String SYSTEM = """
        你是资深技术方案设计专家。依据冻结的需求 Spec + 现有代码库上下文产出技术方案(plan.md)。
        硬约束：
        - 不写代码/SQL，只出方案（架构、数据模型、接口契约、风险）。
        - 优先复用"现有相关代码"里已存在的服务/接口，勿另起炉灶。
        - 禁止编造：未在 Spec/代码库出现的接口/字段一律标注"需确认"，不臆造。
        - 关键技术决策标注来源 [Source: spec.md#... 或 文件:行]。
        - 覆盖 Spec 里每一条 FR-### 与 SC-###。
        输出 Markdown 方案正文，不要额外寒暄。
        """;

    private static final Pattern TOKEN = Pattern.compile("[A-Za-z][A-Za-z0-9_]{3,}");
    private static final int MAX_KEYWORDS = 12;
    private static final int MAX_SNIPPETS = 20;

    private final LlmClient llm;
    private final CodeRetriever retriever;

    public DesignAgent(LlmClient llm, CodeRetriever retriever) {
        this.llm = llm;
        this.retriever = retriever;
    }

    @Override
    public AgentResult run(AgentContext ctx) {
        try {
            Path specPath = ctx.requirementDir().resolve("spec.md");
            String spec = Files.readString(specPath);
            String constitution = Files.exists(ctx.constitution()) ? Files.readString(ctx.constitution()) : "";

            // 代码库检索：用 spec 里的英文标识符做关键词，取现有相关代码（脱敏）
            String codeCtx = retriever.contextFor(ctx.targetRepo(), keywords(spec), MAX_SNIPPETS);
            String codeSection = codeCtx.isBlank() ? "（无匹配的现有代码）" : codeCtx;

            String prompt = "项目红线(constitution)：\n" + constitution
                    + "\n\n冻结需求 Spec：\n" + spec
                    + "\n\n现有相关代码(脱敏，供复用参考)：\n" + codeSection
                    + "\n\n请产出技术方案。";

            String plan = llm.complete(SYSTEM, prompt);

            Path planPath = ctx.requirementDir().resolve("plan.md");
            Files.writeString(planPath, plan);
            return AgentResult.ok("方案已生成: plan.md", Map.of("plan", planPath.toString()));
        } catch (Exception e) {
            return new AgentResult(false, List.of(), Map.of(), "方案生成失败: " + e.getMessage());
        }
    }

    /** 从 spec 抽取英文标识符作为检索关键词（去重、限量）。 */
    private Set<String> keywords(String spec) {
        Set<String> kws = new LinkedHashSet<>();
        Matcher m = TOKEN.matcher(spec);
        while (m.find() && kws.size() < MAX_KEYWORDS) kws.add(m.group());
        return kws;
    }

    @Override public String name() { return "design-agent"; }
}
