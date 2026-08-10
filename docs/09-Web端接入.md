---
title: "产研能效系统 · Web 端接入（app.html 连真后端）"
created: 2026-07-16
status: 已实测（浏览器 UI → 同源 REST → Spring → DeepSeek → 方案渲染）
---

# Web 端接入：前端连真后端

> 把交互原型 `app.html` 从 mock 接到真实引擎：Spring 加 REST 层暴露真实 Agent，前端同源调用，DeepSeek 真生成。

## REST 层（`web/PipelineController`）

| 端点 | 作用 | 真调 |
|---|---|---|
| `GET /api/health` | 探测 + 返回当前 LlmClient 实现 | — |
| `POST /api/design` `{prd, feedback?}` | DesignAgent 真生成技术方案 | DeepSeek |
| `POST /api/code` `{design, feedback?}` | 编码 Agent 真生成代码 | DeepSeek |
| `POST /api/eval` `{prd, artifact}` | LLM-judge 真评测 → JSON verdict | DeepSeek |

- 生成走注入的 `LlmClient`（`LLM_PROVIDER`/`LLM_API_KEY` 决定模型），`@CrossOrigin`。
- `app.html` 拷贝到 `src/main/resources/static/`，服务器**同源托管**（`/app.html`），前端 `fetch("/api/…")` 无 CORS。

## 前端（`app.html`）

- 启动时 `initBackend()` 探测 `/api/health`：连上则顶栏显示「已连真后端」，各阶段走真实 `fetch`；探测不到自动回退 mock（所以发布的 Artifact 仍可独立运行）。
- design/code 阶段渲染真实返回；test 阶段展示 `/api/eval` 的真实 verdict（不达标 → 回退编码返工，接引擎反馈闭环语义）。

## 实测

- `curl /api/health` → `{"llm":"OpenAiCompatLlmClient","ok":true}`
- `curl /api/design` → 返回 DeepSeek 真生成的完整技术方案（FR-SC 覆盖矩阵、架构、数据模型、契约…）
- `curl /api/code` → 返回真实 `MoneyFormatter.java`
- **浏览器**：打开 `http://localhost:8080/app.html` → 点「生成技术方案」→ DesignAgent(DeepSeek) 真产出并渲染在审核卡点，活动日志记录流转。

## 怎么跑（你的环境）

```bash
cd 产研能效系统/java-harness
mvn -q -DskipTests package                       # 打包（用 JDK 21+；本机 Maven 用 JDK 25）
export LLM_PROVIDER=deepseek LLM_API_KEY=sk-... LLM_BASE_URL=https://api.deepseek.com LLM_MODEL=deepseek-chat
java -jar target/java-harness-0.1.0-SNAPSHOT.jar --server.port=8080
# 浏览器打开 http://localhost:8080/app.html
```
注意：jar 用 JDK 21+ 编译，需用相同或更高版本 JVM 运行（本机 `/opt/homebrew/opt/openjdk@25/bin/java`）。

## 前端可切换模型 / 自带 API Key

- 右上角「模型」徽标可点开配置弹窗：选提供商（DeepSeek / 智谱 GLM / OpenAI / 自定义 OpenAI 兼容端点），预设自动填 Base URL 与模型，填入自己的 API Key。
- 配置存浏览器 localStorage，随每次 `/api/*` 请求以 `llm:{baseUrl,model,apiKey}` 传给后端；后端 `PipelineController.resolve()` 据此为**本次请求**临时构造 `OpenAiCompatLlmClient`，否则回退服务器默认（`LLM_PROVIDER/LLM_API_KEY` 装配的 bean）。key 不落日志、不入镜像。
- `/api/health` 返回 `defaultProvider/defaultModel`，徽标据此显示「服务器默认」。GLM 用 base `https://open.bigmodel.cn/api/paas/v4`（客户端自动补 `/chat/completions`）。
- 已实测：带正确 `llm` 覆盖 → 真出评测；带错误 base → 报错（证明用的是覆盖而非默认）。前端预设切换、弹窗均已浏览器实测。

## 访问令牌（防公网滥用）

- `web/ApiTokenFilter`：设了环境变量 `API_TOKEN` 才启用；`/api/health` 放行，其余 `/api/*` 需请求头 `X-Api-Token` 匹配，否则 401。未设则全放行（本地/演示）。
- `/api/health` 返回 `authRequired`，前端据此首次提示输入令牌并存 localStorage、后续请求带 `X-Api-Token`（401 时也会提示重输）。

## 部署（Oracle Always Free · Docker · 8080）

- `java-harness/Dockerfile`：多阶段（Maven+JDK21 打 jar → JRE21 运行），jar 内含前端；key/令牌经 `docker run --env-file` 注入，不入镜像。
- `java-harness/Dockerfile.runtime`：小内存机器备选——本地打好 jar，服务器只拷 jar + 起 JRE，不在服务器编译（1C1G 也稳，带 `-Xmx512m`）。两者最终镜像行为一致，均已本机实测。
- 完整分步见 `deploy/DEPLOY-oracle.md`；环境变量模板 `deploy/harness.env.example`。
- **本机 Docker 实测**：`docker build` 成功；容器内 Java 21 启动、`/api/health` 通；`API_TOKEN` 生效——无令牌调 `/api/design` → 401，带正确 `X-Api-Token` → DeepSeek 真方案。
- 实际上 Oracle 需你的账号/SSH，助手不代劳；文档为可直接复制的命令。

## 边界

- 已通：design / code / eval 三端点真调 + 前端同源接入 + 访问令牌 + Docker 镜像本机实测。
- code 端点当前为直接生成（不含测试闸；`LlmCodingAgent` 的红-绿闭环见 `docs/08`）。
- 仍属工程化：把 REST 从"单阶段独立调用"升级为"由 Orchestrator 驱动的有状态会话"（每需求一个 state、断点续接、后端驱动反馈闭环），以及多需求并发。
