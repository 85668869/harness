# 产品化 P2 · 服务端自驱 + 人在环（HITL）

把 P1 的「前端逐步显式调用」升级为「**服务端后台自驱工作流，人工门禁异步暂停/审批回调恢复**」——镜像引擎 `Orchestrator.drive()` 的语义。

## 为什么不直接用引擎的 `Orchestrator` / `DefaultWorkflow`

引擎的 `DefaultWorkflow` 需要 7 个 Agent（clarify/design/split/coding/test/deploy + eval），其中：
- `coding-agent`（`CodingAgent`）**外壳 `claude` CLI + `mvn test`**，Docker 服务里不可用；
- clarify/split/test/deploy 四个 Agent 无实现。

因此 P2 **复用引擎真 `StateMachine` + `StateStore`**（经 `RequirementService`），在 `DriveService` 里**重演 `Orchestrator.drive()` 的语义**，只驱动 Web/Docker 可运行的三阶段（方案/编码/评测）。

## 机制（`web/DriveService`）

- **后台线程自驱**：`Executors` 守护线程跑 `driveLoop(id)`：CLARIFIED→生成方案、STORY_READY→生成代码、EVALUATING→评测、EVAL_PASSED→归档，逐状态自动推进（不需要用户逐步点按）。
- **人工门禁异步暂停**：到 DESIGNING/CODING/EVAL_PASSED 时，工作线程 `park` 在一个 per-需求的 `CompletableFuture` 上（不占 HTTP 线程）；`pending` 字段暴露当前待审门禁（design/code/archive）。
- **审批回调恢复**：Web `POST /approve|reject/{stage}` → `DriveService.decide()` 完成该 future → 工作线程唤醒，继续下一阶段（**不重跑已产出的阶段**）。决定与当前门禁不匹配则忽略。
- **反馈闭环**：驳回→回退+带反馈（`*_fb.txt`）重跑；评测不达标→自动回退 STORY_READY 返工（`retryCount++`），重新生成代码后再次送人工审核。
- **崩溃恢复**：状态原子落盘（`StateStore` 写 temp+ATOMIC_MOVE）；`@EventListener(ApplicationReadyEvent)` 的 `resumeAll()` 在重启后对所有未完成需求重新 `launch`——停在人工门禁的会再次 `park` 等审批，正在生成的从检查点续跑。
- **自带模型**：每需求选用的 LLM（自带 key）只存内存 `clients`，**绝不落盘**；重启后回退服务器默认模型。

## REST（`web/RequirementController`）

- `POST /api/requirements` {name,prd,llm?} → 创建并 `drive.launch`（即刻自驱）
- `GET /api/requirements[/{id}]` → 列表/详情，并入 `running` + `pending`
- `POST /api/requirements/{id}/approve/{stage}`（design|code|archive）
- `POST /api/requirements/{id}/reject/{stage}`（design|code，带 feedback）
- `POST /api/requirements/{id}/resume` → 兜底继续驱动

## 前端（app.html）

- 创建即自驱；前端**轮询** `GET detail`，按 `{state, running, pending}` 渲染：Agent 生成/评测中→spinner；park 在门禁→审核 UI（Markdown 预览/源码 + 通过/驳回；归档门禁→完成并归档）。
- 看板每 3s 自动刷新，徽标随服务端驱动实时变化（方案生成中/方案待审核/代码待审核/评测中/待归档确认/已完成）。

## 实测（本机 Docker，全程 curl + 浏览器）

- 创建→自动生成方案（CLARIFIED running ~27s）→**park design 门禁**；审批→自动编码→**park code 门禁**；审批代码→自动评测。
- **反馈闭环实证**：评测判不达标（score 0.6）→自动回退 STORY_READY→自动重生成代码→再次 park code 门禁（retryCount++）。审计轨迹含 `EVALUATING→STORY_READY [RecoveryService]`、`STORY_READY→CODING [coding-agent]`。
- 归档决定在 code 门禁被正确忽略（decide 校验 stage）。
- **重启**：`resumeAll` 把 2 个未完成需求重新拉起、re-park 门禁、不重跑。
- 前端：看板 drive-aware 徽标（代码待审核/方案待审核/已完成）+ 自动刷新；打开需求见 rail 高亮当前阶段、代码 `源码` 视图、返工次数。
- 既有 27 单测仍全绿（StateStore 原子写、RequirementService 去全局锁均未破坏引擎）。

## 已知边界 → 下一步 P3

- 评测反复判「代码不完整」而不断返工：根因是**编码阶段以自由文本产出代码、未在真实工程里跑测试**，LLM-judge 从严。这正是 **P3（真测试执行门禁：sandbox 跑 `mvn test`）+ 评测集沉淀**要解决的——把「测试跳过」的 pass-through 换成真 `test-agent`（可复用引擎 `LlmCodingAgent` + `ExecutionEvaluator`）。
- MAX_REWORK 硬上限尚未在 Web 驱动里强制（当前由 code 门禁的人工审核天然节流）；可作为 P3 小加固。
