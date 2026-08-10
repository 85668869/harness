# java-harness（编排骨架 · 设计级 skeleton）

> ⚠️ 这是**设计级骨架**，在本环境**未编译**。编译/运行需 JDK 21 + Maven。
> 目的：把 `docs/04-Java编排骨架.md` 的设计落成可读、可续写的代码结构。

## 结构
```
src/main/java/com/acme/harness/
├── state/       RequirementState · StateMachine · StateStore
├── agent/       Agent · AgentContext · AgentResult · CodingAgent
├── gate/        Gate · GateResult · ReviewGate
├── orchestrator/Orchestrator
└── (llm/ recovery/ spec/ 待续写)
pom.xml
```

## 续写顺序建议
1. `state/*`（先让状态机 + 断点续接跑起来，可单测）
2. `agent/CodingAgent`（包壳已验证的 `/dev-story`）
3. `gate/*` + `orchestrator/Orchestrator`（串主循环）
4. 接 `TestAgent`（包壳 `/test-story`）、`EvalAgent`

## 与已验证部分的关系
`CodingAgent` / `TestAgent` 直接复用 `.claude/commands/` 下已实测的 `/dev-story`、`/test-story`——
Java 只负责编排调度与红线兜底，生成能力沿用现成 Agent。
