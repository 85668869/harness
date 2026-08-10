---
title: "产研能效系统 · Java 编排骨架设计"
created: 2026-07-15
status: skeleton（设计级，未编译；编译需 JDK21 + Maven）
---

# Java 编排骨架设计

> 核心主张：**编排与生成解耦**。Java(Spring) 干编排/状态/门禁/可观测,把生成式重活(编码)外包给成熟 CLI(Claude Code)。
> 对应有赞「企业级对稳定性/观测性要求高 → 用 Workflow 串联多 Agent」——正是 Java + Spring 的主场。

## 一、分层架构

```
┌─────────────────────────────────────────────────────────┐
│  Java 编排层 (Spring Boot)  —— 自研核心                    │
│                                                           │
│  Orchestrator ── StateMachine ── Gate ── Recovery         │
│       │              │            │         │             │
│       │         state.yaml    门禁判定   故障分级          │
│       ▼                                                   │
│  Agent 注册表                                              │
│   ├─ DesignAgent  ─→ LlmClient(Anthropic Java SDK)  纯JVM │
│   ├─ CodingAgent  ─→ subprocess: claude -p /dev-story 包壳 │
│   ├─ TestAgent    ─→ subprocess: mvn test + LLM 归因       │
│   └─ EvalAgent    ─→ LLM-judge(JVM) + subprocess promptfoo │
│                                                           │
│  文件驱动: SpecStore 读写 spec/plan/story/tasks/state      │
│  可观测: Spring Actuator + Micrometer                     │
└─────────────────────────────────────────────────────────┘
                    │ 只传文件路径，不传对话历史
                    ▼
            requirements/<id>/  (spec·stories·state·report)
            target-repo/        (被开发的 Java 工程)
```

## 二、包结构

```
com.acme.harness
├── HarnessApplication              Spring Boot 入口
├── orchestrator/
│   ├── Orchestrator                协调者：驱动主循环（调度/门禁/汇报/重试）
│   └── RoutingService              复杂度分级路由 L0–L4
├── state/
│   ├── RequirementState            状态枚举 + 合法流转
│   ├── StateMachine                流转校验 + 记录
│   └── StateStore                  读写 state.yaml（SnakeYAML）
├── agent/
│   ├── Agent                       统一接口 run(ctx)→result
│   ├── AgentContext / AgentResult  IO（record，只带文件路径）
│   ├── DesignAgent · CodingAgent · TestAgent · EvalAgent
│   └── AgentRegistry
├── spec/
│   ├── SpecStore                   文件驱动读写
│   └── StoryFile                   7 层上下文模型
├── gate/
│   ├── Gate                        门禁接口 check→GateResult
│   ├── ClarifyGate · ReviewGate · SyntaxGate · DeployGate
│   └── ConstitutionCheck           红线硬校验
├── llm/
│   └── LlmClient                   Anthropic Java SDK 封装（可换 Spring AI）
├── recovery/
│   ├── FaultLevel                  RETRYABLE / ROLLBACK / ABORT
│   └── RecoveryService
└── config/HarnessProperties
```

## 三、六支柱 → Java 组件映射

| 支柱 | Java 组件 | 说明 |
|---|---|---|
| Identity | `ConstitutionCheck` + 各 Agent 的 system prompt 资源 | 红线在 Gate 里硬校验 |
| Orchestration | `Orchestrator` + `RoutingService` | Workflow 串联，非重型 agentic |
| Context | `SpecStore` + `StoryFile`（7 层） | 只传路径，渐进式加载 |
| Gate | `Gate` 接口族 + `ConstitutionCheck` | 生成/评估分离 |
| Recovery | `StateMachine` + `StateStore` + `RecoveryService` | 断点续接 + 故障三分级 |
| Evolution | Story 的 Dev Record 写回（`SpecStore`） | 经验飞轮跨 story |

## 四、核心接口签名

```java
// 统一 Agent 接口 —— 文件驱动，输入只给路径
public interface Agent {
    AgentResult run(AgentContext ctx);
    RequirementState producesState();   // 成功后应流转到的状态
}

public record AgentContext(
    Path requirementDir,     // requirements/<id>/
    Path targetRepo,         // 被开发的 Java 工程
    Path constitution,       // .harness/constitution.md
    Path storyFile,          // 可空：编码/测试环节的输入
    ComplexityLevel level) {}

public record AgentResult(
    boolean ok,
    List<Finding> findings,  // 归因/问题（测试 Agent 用）
    Map<String,String> outputs, // 产出文件路径
    String summary) {}       // 写入 CP 检查点

// 门禁
public interface Gate {
    GateResult check(AgentContext ctx, AgentResult upstream);
}
public record GateResult(boolean passed, boolean humanRequired, List<Finding> findings) {}
```

## 五、一个需求的执行时序

```
Orchestrator.drive(requirementDir):
  state = StateStore.load()                    // 断点续接：从上次状态继续
  level = RoutingService.route(spec)           // L0–L4 决定跳过哪些阶段
  while (!state.terminal()):
    step  = plan(state, level)                 // 下一个 Agent + 对应门禁
    result = registry.get(step.agent).run(ctx) // 派活（文件驱动）
    if (!result.ok):
        RecoveryService.handle(result) → 重试/回退/中止; continue
    gr = gates.get(step.gate).check(ctx, result)
    if (gr.humanRequired && !approved):
        pause() → 钉钉/IM 通知，等人工确认（HITL）
    if (gr.passed):
        state = StateMachine.advance(state, step.to)
    else:
        RecoveryService.rollback(step.rollbackTo)
    StateStore.save(state, result.summary)     // 记录流转 + CP 摘要
```

## 六、关键点：CodingAgent 如何包壳 Claude Code

```java
@Component
public class CodingAgent implements Agent {
  public AgentResult run(AgentContext ctx) {
    // 1) 用现成 /dev-story 命令驱动 Claude Code（headless）
    //    claude -p "/dev-story <storyFile>"  在 targetRepo 下运行
    int code = process(ctx.targetRepo(),
        "claude", "-p", "/dev-story " + ctx.storyFile());
    // 2) 红线：测试没过不算完成 —— 独立再跑一次构建测试
    int test = process(ctx.targetRepo(), "mvn", "-q", "test");
    boolean ok = (code == 0 && test == 0);
    // 3) 产出与 Dev Record 已由 Claude Code 写回 story 文件（文件驱动）
    return new AgentResult(ok, List.of(),
        Map.of("story", ctx.storyFile().toString()),
        ok ? "编码完成，测试通过" : "编码或测试失败，交 Recovery");
  }
}
```

要点：
- **不重写 Agent**——把 Claude Code 当子进程,喂 story 文件路径,收代码 + 测试结果。
- **红线在 Java 侧兜底**——协调者独立再跑 `mvn test`,不信 Agent 自报"完成"(生成/评估分离)。
- **纯 JVM 的 Agent**(方案设计/评测)走 `LlmClient` → Anthropic Java SDK,不出进程。

## 七、技术选型与依赖(pom 要点)

| 用途 | 依赖 | 备注 |
|---|---|---|
| 运行时 | JDK 21 | record/sealed/switch 模式匹配 |
| 框架 | Spring Boot 3.x | Web/DI/配置/Actuator |
| LLM | Anthropic 官方 Java SDK 或 Spring AI(1.0) | 工具调用 + 流式 |
| YAML | SnakeYAML | 读写 state.yaml |
| Markdown | flexmark / commonmark-java | 解析 spec/story |
| 可观测 | Micrometer + Actuator | Token/耗时/交付率埋点 |
| 编码底座 | 外部 `claude` CLI | subprocess，不入 pom |
| 评测(可选) | 外部 `promptfoo` CLI | subprocess |

## 八、落地边界与现状（已部分实测）

用本机 JDK 17 + `javac` 直接编译运行（无 Maven 依赖网络，故用零依赖 `Verify` 入口实证；JUnit 版留给你 `mvn test`）：

| 模块 | 状态 | 实证 |
|---|---|---|
| `demo-codebase-java/`（目标代码 Java 版） | ✅ **`mvn test` 通过** | JUnit **7/7**（surefire）；另 `Verify` 零依赖 8/8 |
| `java-harness/state/`（状态机核心） | ✅ 编译 + 运行 | `StateVerify` **6/6**；`StateMachineTest` **4/4** |
| `java-harness` 编排引擎（Orchestrator/Workflow/Gate/ApprovalPort） | ✅ **`mvn test` 9/9 通过** | `OrchestratorTest` 4/4 + `HarnessApplicationTests` 1/1 + state 4/4，BUILD SUCCESS |
| Agent 生成侧（CodingAgent 包壳 Claude Code、LlmClient） | 🟡 编译通过、运行未接线 | `CodingAgent` 结构就位；接真 `/dev-story`、`LlmClient` 待续写 |

### 编排引擎已验证的行为（OrchestratorTest）
- **happyPath_runsToCompleted**：`REQUIREMENT_RECEIVED → … → COMPLETED` 全链路 7 阶段 × 2 跳 = 14 次流转，人工门禁自动批准。
- **humanRejected_rollsBack**：人工门禁拒绝 → 回退到检查点（`CLARIFIED`）。
- **agentFailure_rollsBack**：Agent 失败 → 回退到检查点（`STORY_READY`）。
- **resumesFromInProgress**：状态停在 in-progress（模拟崩溃）→ 恢复时退回检查点重跑 → 走到 COMPLETED（断点续接）。
- **contextLoads**：Spring 全 bean 装配成功（Orchestrator/DefaultWorkflow/Gates/CodingAgent/Config）。

> 每阶段两跳（检查点 → in-progress → 检查点）全程持久化到 `state.yaml`；in-progress 是断点续接的锚点。人工确认经 `ApprovalPort` 抽象（生产接 IM 卡片，测试注入自动批准/拒绝桩）。

> Maven 配置：`~/.m2/settings.xml` 的镜像已改为 `<mirrorOf>*,!central</mirrorOf>`——优先内网 Nexus，Nexus 拉不到时回退 Maven 中央仓库（需机器能访问公网 central）。备份见 `settings.xml.bak`。

### 两个工程的关系（重要）
- `java-harness/` = **引擎**，已是标准 Maven 项目（pom + src/main + src/test）。
- `demo-codebase-java/` = **目标产品仓库替身**，独立 Maven 项目（artifactId=orders-demo），**不并入** harness。
- 生产中 harness 对团队现有仓库操作；`CodingAgent` 用子进程 `mvn test` 去构建目标仓库。
- 构建：demo 直接 `mvn test`（已验证 7/7）；harness 首次需连内网 Nexus 拉 Spring 依赖。

- JUnit 交付物：`demo-codebase-java/.../OrderExportServiceTest.java`、`java-harness/.../StateMachineTest.java`（供你 `mvn test`，本机无法拉 JUnit 依赖故未在此跑）。
- 复跑（零依赖）：
  ```bash
  # 目标代码 Java 版
  cd demo-codebase-java && javac -d out src/main/java/com/acme/orders/*.java verify/Verify.java && java -cp out com.acme.orders.Verify
  # 状态机模块
  cd java-harness && javac -d out src/main/java/com/acme/harness/state/*.java verify/StateVerify.java && java -cp out com.acme.harness.state.StateVerify
  ```

**续写顺序**：state 模块（已可编译可测）→ `CodingAgent` 包壳（复用 `/dev-story`）→ `Gate` + `Orchestrator` 串主循环 → 接 `TestAgent`（复用 `/test-story`）→ `EvalAgent`。
- 目标代码库换 Java 已验证：`export` 功能 → `OrderExportService` + JUnit，**story/harness 模板一字未改**。
