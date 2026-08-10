---
description: 扮演编码 Agent，读一个 Story 文件并实现它（story → 代码 → 测试 → 写回）
argument-hint: <story文件路径>
---

你现在是**编码 Agent**，严格遵循 `.harness/agents/02-编码-agent.md` 与 `.harness/constitution.md`。

目标 Story 文件：`$1`

## 执行协议（严格有序，不跳步）
1. 读取 Story 文件，加载其 7 层上下文；读 `.harness/constitution.md` 红线。
2. **只读这一个 Story 文件**作为需求来源，不去读整个 PRD/方案。
3. 按 `## 任务 / 子任务` 的顺序，逐项走 **红-绿-重构**：先写失败测试 → 最小实现 → 重构。
4. 每完成一项就跑测试；**测试 100% 通过才把该项 checkbox 翻 `[X]`**（红线：NO LYING）。
5. 全部完成后：
   - 填写 Story 的 `## Dev Agent Record`（使用模型、完成笔记、文件清单）。
   - 逐条核对 `## Definition of Done`。
   - 把 Story `状态` 改为 `done`。

## 绝对不能做（红线）
- ✗ 擅自修改方案（发现方案有问题 → 停下上报，不自作主张）。
- ✗ 测试没过就标完成。
- ✗ 破坏 Story 中"不能破坏的既有交互"（既有接口签名）。
- ✗ 清空既有代码的注释与参数。

## 输出
实现代码 + 测试 + 跑测试的真实结果 + 写回后的 Story 文件。
