package com.acme.harness.agent;

import static org.junit.jupiter.api.Assertions.*;

import com.acme.harness.agent.AgentContext.ComplexityLevel;
import com.acme.harness.llm.LlmClient;
import com.acme.harness.retrieval.CodeRetriever;
import com.acme.harness.retrieval.Redactor;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** 方案设计 Agent 测试：用确定性桩 LlmClient，验证读 spec → 调 LLM → 写 plan.md（无需 API key）。 */
class DesignAgentTest {

    private AgentContext ctx(Path dir) {
        return new AgentContext(dir, dir, dir.resolve("constitution.md"), null, ComplexityLevel.L3);
    }

    private final CodeRetriever retriever = new CodeRetriever(new Redactor());

    @Test void generatesPlanFromSpec_withCodeContext(@TempDir Path dir) throws IOException {
        Files.writeString(dir.resolve("spec.md"), "# Spec\n- FR-001 OrderExport 支持导出\n- SC-001 P95<3s\n");
        // 目标仓库里放一个"现有代码"，检索应把它喂进 prompt 供复用
        Files.writeString(dir.resolve("OrderExportService.java"), "class OrderExportService { void export() {} }\n");

        LlmClient fake = (system, user) -> {
            assertTrue(user.contains("FR-001"));                  // spec 进了 prompt
            assertTrue(user.contains("OrderExportService"));      // 检索到的现有代码进了 prompt
            return "# 技术方案\n- 复用 OrderExportService [Source: spec.md#FR-001]\n";
        };
        var result = new DesignAgent(fake, retriever).run(ctx(dir));

        assertTrue(result.ok());
        assertTrue(Files.readString(dir.resolve("plan.md")).contains("技术方案"));
    }

    @Test void llmFailure_returnsNotOk(@TempDir Path dir) throws IOException {
        Files.writeString(dir.resolve("spec.md"), "x");
        LlmClient boom = (system, user) -> { throw new RuntimeException("api down"); };
        var result = new DesignAgent(boom, retriever).run(ctx(dir));

        assertFalse(result.ok());
        assertTrue(result.summary().contains("失败"));
    }
}
