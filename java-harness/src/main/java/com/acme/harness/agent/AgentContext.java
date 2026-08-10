package com.acme.harness.agent;

import java.nio.file.Path;

/**
 * Agent 输入。只携带文件路径与元信息，不携带对话历史（文件驱动、可追溯、可恢复）。
 */
public record AgentContext(
        Path requirementDir,   // requirements/<id>/
        Path targetRepo,       // 被开发的目标工程（Java）
        Path constitution,     // .harness/constitution.md
        Path storyFile,        // 可空：编码/测试环节的输入 story
        ComplexityLevel level  // L0–L4
) {
    public enum ComplexityLevel { L0, L1, L2, L3, L4 }
}
