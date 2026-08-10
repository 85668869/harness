# 产研能效系统（Harness 脚手架）

以 **PRD 为唯一信息来源**，自动化推进 **① 方案设计 → ② 编码 → ③ 测试 → ④ 效果评测** 的 Multi-Agent 研发链路。
设计基于 Harness 工程六支柱 + spec-driven 实践（spec-kit / BMAD），文件驱动、阶段人工门禁、可追溯可恢复。

## 目录结构

```
产研能效系统/
├── README.md                    ← 你在这里
├── docs/                        方案文档
│   ├── 00-选型与机制分析.md      开源选型 + 可抄机制 + 避坑清单
│   ├── 01-架构设计.md            全链路架构 + 分工 + 状态机 + 落地路线
│   ├── 02-demo验证记录.md        编码 Agent 闭环 + 经验飞轮（已实测）
│   ├── 03-测试Agent验证.md       ②→③ 串联 + 独立补测归因（已实测）
│   ├── 04-Java编排骨架.md         编排与生成解耦 + Java 骨架设计
│   ├── 05-Java编排引擎验证.md     引擎 mvn test + 回退 + 断点续接（已实测）
│   ├── 06-代码库检索.md           grep+符号索引+脱敏，接入方案设计（已实测）
│   ├── 07-反馈闭环.md             评测不过→自动回退返工+重试上限（已实测·差异化点）
│   ├── 08-真端到端验证.md         全 DeepSeek 真调 + 整机一次驱动（已实测）
│   └── 09-Web端接入.md            app.html 连真后端（REST + 同源托管，已实测）
├── app.html                     交互原型（连真后端则真调，否则 mock；已发布为 Artifact）
├── overview.html                项目总览页（全链路+六支柱+状态机+验证状态，汇报/交接用）
├── dashboard.html               需求执行看板（读 state.data 生成）
├── tools/dashboard.py           看板生成器（python3 tools/dashboard.py 刷新）
├── .claude/commands/            可复用驱动命令：dev-story / test-story
├── .harness/                    引擎（约束/模板/角色/脚本），跨需求复用
│   ├── constitution.md          项目红线（贯穿全程的硬门禁）
│   ├── agents/                  5 个 Agent 能力说明书（身份/IO/能力/约束）
│   ├── templates/               spec / clarify / story / tasks / state 模板
│   ├── knowledge/               私有知识库（需自研：规范/领域/选型/资产）
│   └── scripts/                 机器静默执行（preflight / new-requirement）
├── demo-codebase/               验证用目标代码库（Python，18 测试 OK）
│   ├── orders/                  models·repository(既有) + export·export_task(产出)
│   └── tests/                   test_export · test_export_task · test_edge_cases
├── demo-codebase-java/          目标代码 Java 版（同 story 产出，Verify 8/8）
├── coding-target/               DeepSeek 编码底座验证目标（MoneyFormatter + Verify）
├── java-harness/                Java(Spring) 编排引擎 + REST（mvn test 23/23）
│   ├── src/main/java/com/acme/harness/  state·orchestrator·gate·agent·llm·eval·retrieval·web
│   ├── src/main/resources/static/app.html   同源托管的前端
│   └── .env.example             LLM_PROVIDER/key 配置示例（换模型=改配置）
└── requirements/                每个需求一个目录（产物 + 状态机；005 为真实端到端运行）
    └── 000-示例需求/            已走完 clarify 的示例
        ├── spec.md              冻结 Spec（唯一信息源）
        ├── state.yaml           状态机 + 检查点
        ├── test-report.md       测试 Agent 归因报告
        ├── tasks.md · contracts/ · stories/
```

## 快速开始

```bash
# 1) 前置检查（校验脚手架 + MCP/版本/埋点占位）
bash .harness/scripts/preflight.sh

# 2) 新建一个需求（从模板初始化 spec/state/子目录）
bash .harness/scripts/new-requirement.sh 001 用户批量导出订单
```

## 一个需求怎么流动

1. **接收 → 澄清**：过 `templates/clarify-checklist.md` 的 9 维扫描，≤5 问回写，冻结 `spec.md`。
2. **方案设计**：`agents/01` 读冻结 Spec + 代码库检索 + 知识库 → `plan.md`/`data-model.md`/`contracts/`。
3. **门禁**：`/analyze` 覆盖缺口审计 + 人工评审（生成/评估分离）。
4. **拆解 → Story**：`tasks.md`（`[P]/[US]` 格式）→ `stories/` 下 7 层上下文 story 文件。
5. **编码**：`agents/02` 每实例只读一个 story 文件，红-绿-重构，写回 `Dev Agent Record`。
6. **测试**：`agents/03` 生成→跑→保留提升覆盖，失败归因（只测不修）。
7. **评测**：`agents/04` promptfoo/DeepEval + 执行型评测，不达标 → Recovery 回退。
8. **上线门禁**：用户最终确认 → 部署。

全程 `state.yaml` 记录状态流转与检查点，任意中断可断点续接。

## 验证进展（已实测，可复跑）

在 `demo-codebase/` 上用示例需求跑通了两块核心机制，`cd demo-codebase && python3 -m unittest discover -s tests -t .` → `18 tests OK (expected failures=1)`：

- ✅ **编码 Agent 单点闭环**：story → 红绿重构 → 测试过才写回（`docs/02`）。
- ✅ **经验飞轮**：story 000.1 的 Dev Record 跨传到 000.2 第④层并真正用上（`docs/02`）。
- ✅ **②→③ 串联**：测试 Agent 独立补测，发现 1 个集成缺口 + 1 个需求歧义，只测不修交回（`docs/03`、`test-report.md`）。
- ✅ **Java 目标代码**：同一份 story 000.1 产出 Java（`demo-codebase-java/`，独立 Maven 项目），`mvn test` **7/7** 通过——story/harness 模板零改动（`docs/04`）。
- ✅ **Java 编排引擎跑通**：`java-harness` `mvn test` **23/23 通过**——全链路 `REQUIREMENT_RECEIVED → … → COMPLETED`（14 次流转）、人工拒绝回退、Agent 失败回退、断点续接、全 bean 装配。`~/.m2/settings.xml` 镜像 `*,!central`（Nexus 优先、Central 回退）。
- ✅ **反馈闭环（差异化点）**：评测不达标 → 引擎**自动回退返工**（重跑编码/测试/评测）→ 达标则完成，反复不过则达上限（3）中止；生成/评估分离（`EvalAgent` 出分、`EvalGate` 判定）。`FeedbackLoopTest` 全绿（`docs/07`）。
- ✅ **生成侧适配器 + 多模型**：`LlmClient` 接口 + `AnthropicLlmClient` / `OpenAiCompatLlmClient`（DeepSeek/OpenRouter/vLLM 等），`LLM_PROVIDER` 一键切换；`DesignAgent`（spec→plan.md）。`LlmClientWireTest` 用本地 HttpServer 真实收发验证两种线格式。换模型=改配置（见 `java-harness/.env.example`）。
- ✅ **代码库检索**：`retrieval` 包——grep 检索 + AST-lite 符号索引 + 脱敏（送模型前掩码密钥），已接入 `DesignAgent`（方案设计看现有代码、优先复用）。检索层无需 key，`RetrievalTest` 全绿；向量 RAG 层留接口接缝（`docs/06`）。
- ✅ **可视化**：`app.html`（交互原型，已发布 Artifact）+ `overview.html`（项目总览）+ `dashboard.html`（需求执行看板）。自包含、主题自适应、无需后端。
- ✅ **真·端到端（全 DeepSeek）**：方案设计→合规 `plan.md`、**编码底座** `LlmCodingAgent`（写码→javac→测试过才算完成，无需 Claude Code）、**评测** `LlmJudgeEvaluator`、**真闭环**（残缺→判不达标→返工→判达标）。
- ✅ **整机一次驱动**：`RealPipelineTest` 把三个真 DeepSeek Agent 串进真实引擎（状态机+门禁+反馈闭环），一次 `drive()` `CLARIFIED→…→COMPLETED`（12 流转/0 返工/14.5s），`state.data` 落到 `requirements/005` 且看板可读。
- ✅ **Web 端连真后端**：`java-harness` 加 REST 层（`/api/design|code|eval`，`web/PipelineController`），`app.html` 同源托管并 `fetch` 真调；实测浏览器点「生成技术方案」→ DeepSeek 真产出并渲染在审核卡点。见 `docs/09`。复跑 `RealDeepSeek*Test` / `RealPipelineTest`（`@EnabledIfEnvironmentVariable`，平时跳过）。
- ⏳ 待接（需凭证环境）：真·LLM 调用与 `CodingAgent` 的真 `/dev-story`——本沙箱无 key 且嵌套 `claude` 未登录，故仅结构接好。

## 拿到 API key 后：端到端启动清单

代码侧已无缺口，端到端只差凭证。到有 key 的环境后：

```bash
# 1) 选模型后端（三选一）
export LLM_PROVIDER=deepseek LLM_API_KEY=sk-...          # 或 anthropic + ANTHROPIC_API_KEY
#    详见 java-harness/.env.example

# 2) 引擎 + 生成适配器回归（应仍 14/14）
cd java-harness && mvn test

# 3) 让 DesignAgent 真出方案：起一个需求 → 冻结 spec → 驱动到 DESIGN 阶段
#    （方案设计走 LlmClient，会真调所选模型产出 plan.md）

# 4) CodingAgent 真 /dev-story：确保 `claude` CLI 已登录（claude 里 /login），
#    或让 CodingAgent 改包支持 DeepSeek 的编码底座（如 Aider）
```

剩余待建（非代码，属工程/资源）：**代码库检索(RAG/AST/grep)**、**评测集(种子/Badcase/对抗/场景)**——见下。

## 工程缺口进度

1. ✅ **代码库检索**— grep+符号索引+脱敏已做实并接入方案设计；向量 RAG 层留接口（`docs/06`）。
2. ✅ **反馈闭环**— 评测不过→自动回退返工+重试上限已跑通（`docs/07`）。
3. 🟡 **评测器/评测集**— 执行型评测器 `ExecutionEvaluator`（跑 `mvn test` 判通过率，**无需 key**）已做实测通（`EVALUATOR=exec`）；仍待接 LLM-judge 主观评测(需 key) 与评测集(种子/Badcase/对抗/场景)。

## 定位提醒

这是 **v1 半自动**形态：Agent 跑 + 每阶段人工门禁。「PRD 唯一来源 + 全自动无人值守」是终局（AI 自主阶段），不是起点。先在单职能、单仓库、低优先级小需求上跑通并积累评测数据，再扩边界。
