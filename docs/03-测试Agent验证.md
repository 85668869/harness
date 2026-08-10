---
title: "产研能效系统 · 测试 Agent 验证（②→③ 串联）"
created: 2026-07-15
---

# 测试 Agent 验证：②编码 → ③测试 串联

> 目的：验证测试 Agent 作为**独立裁判**，能对编码 Agent 的产出做补测与归因，
> 并守住「生成/评估分离」「只测不修」两条红线。
> 结论：**成立**——独立补测发现了编码 Agent 自测漏掉的 1 个集成缺口 + 1 个需求歧义，且未越权修复。

## 怎么串联的

```
编码 Agent（②）  ──产出代码+自测──▶  测试 Agent（③）
  story 000.1/000.2                    │ 读验收标准+代码+已有测试
  各自单元测试全绿                      │ 生成独立补测（边界/集成/契约）
                                       │ 运行 + 归因
                                       ▼
                              test-report.md（findings + 交回建议）
                                       │ 只测不修
                                       ▼
                     交回编码 Agent（F-1）/ 澄清（F-2）
```

驱动命令：`/test-story <story路径>`（见 `.claude/commands/test-story.md`，落地 `agents/03-测试-agent.md`）。

## 关键验证点

| 设计 | 证据 |
|---|---|
| 生成/评估分离 | 测试 Agent 未参与生成，独立补 5 个用例，覆盖编码 Agent 没测的边界/集成 |
| 独立裁判能发现盲区 | 发现 **F-1 集成缺口**：`export_orders` 异步判定没接上 `export_task`（两 story 各自绿、集成未通） |
| 区分 bug 与需求歧义 | **F-2** 金额舍入方向未定义 → 标 NEEDS-CLARIFICATION 交回澄清，不擅自拍板 |
| 只测不修（红线） | 未改任何业务代码；缺口用 `@expectedFailure` 编码为待办，修复后会翻成 unexpected success |
| 不破坏 CI | 全套 18 用例 `OK (expected failures=1)`，已知缺口不使套件变红 |

## 运行结果

```
Ran 18 tests   OK (expected failures=1)
= 编码自测 7(story1) + 6(story2) + 测试Agent补测 5(4绿 + 1预期失败)
```

## 产出

- 补充测试：`demo-codebase/tests/test_edge_cases.py`
- 报告：`requirements/000-示例需求/test-report.md`（覆盖、结果、findings、归因、交回）
- 命令：`.claude/commands/test-story.md`

## 顺带暴露的真实闭环需求

F-1 正是"评测/测试不过 → 回退驱动返工"闭环的第一个真实触发点：
测试 Agent 交回 → 澄清 F-2 → 编码 Agent 开 story 000.3 补齐 → 复测 → 移除 expectedFailure。
这条链路一旦用 LangGraph 编排+状态机自动串起来，就是本系统的差异化点（见 `docs/00`「最大空白」）。
