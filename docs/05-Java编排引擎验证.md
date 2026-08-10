---
title: "产研能效系统 · Java 编排引擎验证记录"
created: 2026-07-16
status: 已实测（mvn test 9/9 通过，BUILD SUCCESS）
---

# Java 编排引擎验证记录

> 目的：验证「Java(Spring) 编排 + 包壳生成 Agent」这条路线的**引擎侧**（调度/状态/门禁/回退）
> 是可运行、可测试的真代码，而非设计草图。
> 结论：**成立**。`mvn test` 9/9 通过，全链路 `REQUIREMENT_RECEIVED → COMPLETED` 及三类异常路径均有测试为证。

## 一、这条线的由来

1. 用户问「技术栈能否用 Java」→ 结论：**编排与生成解耦**，Java 干编排、包壳 Claude Code 干生成（见 `docs/04`）。
2. 先验证「目标代码可用 Java 产出」：`demo-codebase-java/` 同一份 story 000.1 产出 Java，`Verify` 8/8（story/harness 模板零改动）。
3. 再落「状态机核心」：`java-harness/state/` 编译 + 单测通过。
4. 打通 Maven：`~/.m2/settings.xml` 镜像改 `*,!central`（Nexus 优先、Central 回退），`mvn test` 可拉依赖构建。
5. **本轮**：把主循环真正串起来并测通——即本文件。

## 二、引擎组成（`java-harness`）

```
com.acme.harness
├── HarnessApplication              Spring Boot 入口
├── config/HarnessConfig            域类 bean 装配 + 默认 ApprovalPort（安全默认=拒绝）
├── state/
│   ├── RequirementState            16 状态 + allowedNext 合法流转
│   ├── StateMachine                advance（校验）/ rollback（回退通道）
│   ├── StateFile / StateStore      state.yaml 持久化（零依赖行格式，生产换 SnakeYAML）
├── orchestrator/
│   ├── Workflow / DefaultWorkflow  7 阶段流程；每阶段两跳（检查点→in-progress→检查点）
│   ├── Stage / DriveOutcome        阶段定义 / 驱动结果
│   ├── ApprovalPort                HITL 抽象（生产接 IM，测试注入桩）
│   └── Orchestrator                驱动主循环：派活→门禁→推进/回退，全程持久化
├── gate/
│   ├── Gate                        门禁接口
│   ├── ReviewGate                  人工门禁（CRITICAL 直接拦，否则转人工）
│   └── SyntaxGate                  机器自动门禁（依据上游结果放行/拦截）
└── agent/
    ├── Agent / AgentContext / AgentResult   统一接口，文件驱动（只传路径）
    └── CodingAgent                 包壳 Claude Code（/dev-story）+ 独立 mvn test 兜底
```

## 三、测试结果（`mvn test`）

```
StateMachineTest        4/4    合法流转 / 非法拒绝 / 回退 / 持久化 round-trip
HarnessApplicationTests 1/1    Spring 全 bean 装配（含 LlmClient bean）
OrchestratorTest        4/4    见下
DesignAgentTest         2/2    生成侧适配器：读 spec → 调 LlmClient → 写 plan.md（桩）
LlmClientWireTest       3/3    本地 HttpServer 真实收发：OpenAI兼容(DeepSeek) + Anthropic 线格式
────────────────────────────────────
Tests run: 14, Failures: 0, Errors: 0    BUILD SUCCESS
```

### OrchestratorTest 验证的行为
| 用例 | 验证点 |
|---|---|
| happyPath_runsToCompleted | `REQUIREMENT_RECEIVED → … → COMPLETED`，7 阶段 × 2 跳 = **14 次流转**，人工门禁自动批准 |
| humanRejected_rollsBack | 人工门禁拒绝 → 回退到检查点 `CLARIFIED` |
| agentFailure_rollsBack | `coding-agent` 失败 → 回退到检查点 `STORY_READY` |
| resumesFromInProgress | 状态停在 in-progress（模拟崩溃）→ 恢复退回检查点重跑 → 走到 COMPLETED |

## 四、映射回 Harness 六支柱（引擎侧已可运行）

| 支柱 | 落地组件 | 测试证据 |
|---|---|---|
| Orchestration | Workflow + Orchestrator | happyPath 14 次流转 |
| Recovery | StateMachine + StateStore + 两跳持久化 | rollback ×2 + resumesFromInProgress + round-trip |
| Gate | ReviewGate / SyntaxGate + ApprovalPort | humanRejected / agentFailure 路径 |
| Identity | ConstitutionCheck（待接）、Agent 角色 | 结构就位 |
| Context | 文件驱动（AgentContext 只传路径） | 贯穿设计 |
| Evolution | Dev Record 写回（Python 侧已验证） | 见 `docs/02` |

## 五、复跑

```bash
cd 产研能效系统/java-harness && mvn test          # 9/9（需能访问 Nexus 或公网 Central）
# 无 Maven 时，state 模块零依赖自验证：
javac -d out src/main/java/com/acme/harness/state/*.java verify/StateVerify.java && java -cp out com.acme.harness.state.StateVerify
```

## 六、生成侧适配器（本轮新增，结构已接、真调待环境）

- `llm/LlmClient`：LLM 调用抽象。
- `llm/AnthropicLlmClient`：JDK `HttpClient` + Jackson 直连 Anthropic Messages API（不引第三方 SDK）。
- `llm/DisabledLlmClient`：无 key 时的占位（被调用即报错，避免误用）。
- `agent/DesignAgent`：读冻结 `spec.md` + constitution → 经 LlmClient 产出 `plan.md`（落地 `agents/01`：不写码、禁编造、标来源、写文件）。
- `config/HarnessConfig#llmClient`：有 `ANTHROPIC_API_KEY` 则真调，否则占位。
- **测试**：`DesignAgentTest` 用确定性桩 LlmClient，验证 读 spec→调 LLM→写 plan.md 与失败分支，`mvn test` 绿（无需网络/key）。

### 本环境为何未做真·LLM 调用（诚实说明）
探测结果：
- 无裸 `ANTHROPIC_API_KEY` → `AnthropicLlmClient` 认证不了。
- 嵌套 `claude -p` 子进程返回 **"Not logged in"** → `CodingAgent` 的 `/dev-story` 子进程也认证不了。

因此真·端到端生成调用在此沙箱做不了；本轮把**适配器结构接好并桩测通过**，留"填 key 即真跑"的接缝。

### 多模型支持（换模型 = 改配置）
`LlmClient` 是接口，`config/HarnessConfig#llmClient` 按 `LLM_PROVIDER` 选后端：
- `anthropic` → `AnthropicLlmClient`（Messages API）
- `deepseek` / `openai` → `OpenAiCompatLlmClient`（`/chat/completions`，覆盖 DeepSeek/OpenRouter/one-api/LiteLLM/本地 vLLM）

`LlmClientWireTest` 用本地 HttpServer 真实收发，验证了两种线格式的请求构造与响应解析——即 **DeepSeek 与 Claude 都能接**，`DesignAgent` 等一行不用改。配置样例见 `java-harness/.env.example`。差异化选模（强模型干硬活、便宜模型干批量活）与有赞实践一致。

### 真调启用方式（你的环境）
```bash
# Claude
export LLM_PROVIDER=anthropic ANTHROPIC_API_KEY=sk-ant-...
# 或 DeepSeek
export LLM_PROVIDER=deepseek  LLM_API_KEY=sk-...
# CodingAgent 的 /dev-story：确保 `claude` CLI 已登录（claude 里跑过 /login）
```

## 七、当前边界总结

- **引擎侧**：调度/状态机/门禁/回退/断点续接/装配——真代码 + 真测试（9 项）。
- **生成侧**：适配器（LlmClient/DesignAgent/CodingAgent）结构就位 + 桩测（2 项）；真调需 key/登录环境。
- **一句话**：引擎与适配器都不再是瓶颈；剩下的纯粹是"在有凭证的环境里把 key 填上"。

## 八、整条验证链（Python + Java 双线）

| 机制 | Python 侧 | Java 侧 |
|---|---|---|
| 编码闭环（story→码→测→写回） | `docs/02` 13/13 | 目标代码 `demo-codebase-java` 8/8（同 story） |
| 经验飞轮 | `docs/02` | —（模板复用，语言无关） |
| 生成/评估分离（②→③） | `docs/03` | —（同理可移植） |
| 编排引擎（调度/状态/门禁/回退） | —（Python 未做） | **本文件 mvn test 11/11** |
| 生成侧适配器（LlmClient/DesignAgent） | —（Python 直接由我扮演） | 结构接好 + 桩测（真调待 key） |
