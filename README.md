# 产研能效系统 · Harness

以 **PRD 为唯一来源**、**服务端自驱 + 人在环(HITL)** 的 Multi-Agent 研发流水线：自动推进
**① 方案设计 → ② 编码 → ③ 真实测试 → ④ 效果评测**，可直接在你的 **真实 Git 仓库** 上改代码、跑其测试、产出 **PR / diff**。

基于 Harness 工程六支柱 + spec-driven 实践：文件驱动、状态持久化、阶段人工门禁、真实测试执行、可追溯可恢复。

---

## 能力一览

| 能力 | 说明 |
|---|---|
| **服务端自驱 + HITL** | 创建需求后后台自动推进流水线；到人工门禁(方案/代码/归档)**异步暂停**，审批/驳回**回调恢复**；驳回带反馈重跑 |
| **真实测试执行** | 编码阶段 LLM 产出代码 + 测试，**真 `javac` 编译 + JUnit 5 运行**，失败带真实报错**红-绿修复** |
| **真实仓库接入 + PR** | 关联 Git 仓库 → clone → 基于**现有代码**改动 → 跑**仓库自己的测试命令** → 产出 **git diff + 分支提交**；配 `GITHUB_TOKEN` 自动开 PR |
| **反馈闭环** | 评测不达标 → 自动回退返工(重试上限)；生成/评估分离 |
| **状态持久化 + 断点续接** | 每需求一状态机落盘，服务重启自动续跑 |
| **评测集 · 回归** | 归档需求的真实测试/评测结论累计，看通过率 |
| **成本可观测** | 抓每次 LLM 调用真实 token 用量，按需求/模型聚合 + 估算成本 |
| **安全隔离沙箱** | 跑 LLM 代码时降权非 root + **清空环境(读不到密钥)** + ulimit 资源上限 + 独立目录 |
| **多用户(可选)** | `API_TOKENS` 令牌即身份，各看各的看板 + 归属校验；不配则单租户开放 |
| **模型无关** | Anthropic / DeepSeek / 智谱 GLM / OpenAI 兼容一键切换，前端可填自带 key |

产品化进展见 `docs/10–14`(P1 状态持久化 → P2 服务端自驱+HITL → P3 真测试+评测集 → P4 多用户+成本 → P0-1 真实仓库+PR)，均已本机实测。

---

## 快速开始(Docker)

```bash
cd java-harness
docker build -t harness:local .
docker run -d --name harness --restart unless-stopped \
  -e LLM_PROVIDER=deepseek \
  -e LLM_API_KEY=sk-你的key \
  -e LLM_BASE_URL=https://api.deepseek.com \
  -e LLM_MODEL=deepseek-chat \
  -v harness-data:/app/data \
  -p 8080:8080 harness:local
# 浏览器打开 http://localhost:8080/app.html
```

打开后:**新建需求** → 粘贴 PRD →(可选)关联代码仓库 → 系统自动跑起来,在方案/代码门禁处等你审批。
另有 `overview.html`(项目总览)、`dashboard.html`(看板样式)。

> 云端部署(Oracle 永久免费 / 小内存机器)见 [`deploy/DEPLOY-oracle.md`](deploy/DEPLOY-oracle.md)。

### 在真实仓库上产出 PR

新建需求时填「关联代码仓库」:仓库 URL、分支、测试命令(留空自动探测)。系统会 clone、基于现有代码改动、跑测试、产出 diff 与 `harness/<id>` 分支;若设了 `GITHUB_TOKEN` 且为 github 远端则自动 push 并开 PR,否则 diff 可在界面下载为补丁。

---

## 配置(环境变量)

| 变量 | 作用 |
|---|---|
| `LLM_PROVIDER` / `LLM_API_KEY` / `LLM_BASE_URL` / `LLM_MODEL` | 模型后端(deepseek/openai 兼容);anthropic 用 `ANTHROPIC_*` |
| `API_TOKEN` | 单令牌鉴权(除 `/api/health` 外都需 `X-Api-Token`);不设则开放 |
| `API_TOKENS` | 多用户:`alice:tok1,bob:tok2`,令牌映射用户,各看各的 |
| `GITHUB_TOKEN` | 配了则仓库模式自动 push 分支 + 开 PR |
| `REQ_STORE_DIR` / `SANDBOX_DIR` | 需求数据根 / 代码执行沙箱根(默认 `data/requirements` / `/sandbox`) |

密钥只经 `-e`/env 注入,**不入镜像、不入仓库**。数据卷 `harness-data:/app/data` 存需求状态、产物、评测集、用量。

---

## 架构

```
浏览器 app.html ──REST──▶ Spring Boot(java-harness)
                          ├─ web/           RequirementController · DriveService(后台自驱+HITL) · ApiTokenFilter
                          ├─ RequirementService  需求生命周期 · 真测试执行 · 仓库模式 · 用量/评测集
                          ├─ state/         RequirementState 状态机 · StateStore 原子持久化
                          ├─ orchestrator/  Workflow · Orchestrator(引擎) · Gate/ApprovalPort
                          ├─ agent/         DesignAgent · LlmCodingAgent · EvalAgent
                          ├─ eval/          LlmJudge / ExecutionEvaluator
                          ├─ retrieval/     代码检索(grep+符号索引+脱敏)
                          └─ llm/           LlmClient(Anthropic / OpenAI 兼容) 一键切换
```

**Harness 六支柱**:Identity(红线/约束) · Orchestration(编排自驱) · Context(文件驱动+检索) · Gate(门禁/生成评估分离) · Recovery(状态机+断点续接+三分级回退) · Evolution(评测集/经验飞轮)。

**需求流转**:`RECEIVED → CLARIFIED →(方案·门禁)→ STORY_READY →(编码·门禁)→ TESTING → EVALUATING →(评测)→(归档·门禁)→ COMPLETED`,全程落盘、可断点续接、失败按三分级回退。

---

## 目录结构

```
├── README.md
├── app.html / overview.html / dashboard.html   前端(看板/审核/评测集/用量、总览、看板样式)
├── java-harness/           Java(Spring Boot) 编排引擎 + REST + 内嵌前端(mvn test 27/27)
│   ├── src/main/java/com/acme/harness/  state·orchestrator·gate·agent·llm·eval·retrieval·web
│   └── Dockerfile          多阶段构建(JDK 运行镜像,含 git + JUnit 控制台)
├── deploy/                 Oracle 部署文档 + env 示例
├── docs/                   00–09 设计/验证 · 10 P1 · 11 P2 · 12 P3 · 13 P4 · 14 真实仓库接入
├── demo-codebase/          Python 示例目标库(18 tests)
├── demo-codebase-java/     Java 示例目标库
├── coding-target/          编码底座验证目标
├── .harness/               引擎资产(constitution 红线 / agents / templates / scripts)
├── requirements/           历史需求样例
└── tools/                  看板生成器等
```

---

## 安全说明

编码阶段在容器内执行 LLM 生成的代码,已多层加固:**清空子进程环境**(读不到 `LLM_API_KEY` 等)、**降权非 root** `sandbox` 用户、**独立沙箱目录跑完即清**、数据卷 `0700` 不可穿越、`ulimit`+`-Xmx`+`timeout` 资源上限。
**残留**:未阻断子进程网络出站——公网/多租户更严可用 `docker run --network=none` 的独立执行容器,详见 `docs/12`。

## 定位

单职能、单/多仓库、可控范围的研发提效工具:AI 跑生成 + 人在关键处把关。适合先在低风险小需求上跑通、沉淀评测数据,再扩边界。
