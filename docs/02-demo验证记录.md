---
title: "产研能效系统 · Demo 验证记录（编码 Agent + 经验飞轮）"
created: 2026-07-15
---

# Demo 验证记录：编码 Agent + 经验飞轮

> 目的：用一个真实、可复跑的最小 demo，验证 Harness 设计里两块最关键的机制——
> **① 单点编码闭环（story → 代码 → 测试 → 写回）** 与 **② 经验飞轮（Dev Record 跨 story 传递）**——是否真的成立。
> 结论：**均成立**，有可复现的代码与测试为证。

## Demo 场景

- 需求：`requirements/000-示例需求/`（用户批量导出订单，已走完 clarify 冻结 spec）。
- 目标代码库：`demo-codebase/`（Python 3.11，仅标准库）。
  - 既有代码：`orders/models.py`、`orders/repository.py`（全程零改动，验证"不破坏既有接口"红线）。
- 复跑命令：
  ```bash
  cd 产研能效系统/demo-codebase
  python3 -m unittest discover -s tests -t .
  ```

## 验证一：编码 Agent 单点闭环（story 000.1）

流程严格走 **红 → 绿 → 写回**：
1. **红**：实现不存在，`python3 -m unittest` 报 `ModuleNotFoundError`。
2. **绿**：按 story 任务顺序实现 `orders/export.py` → 7/7 测试通过。
3. **写回**：测试全绿后才翻 `[X]`、填 `Dev Agent Record`、状态改 `done`。

被真实代码验证的红线：

| 红线 | 验证方式 |
|---|---|
| 测试没过不标完成 | 先红后绿，绿了才翻 checkbox |
| 不破坏既有接口 | 复用 `query_orders` 原签名，models/repository 零改动 |
| 宪法金额 DECIMAL(22,6) | 断言 `999.999999` / `0.000000` |
| 数据权限 | 断言他人订单 `NO1003` 不出现在导出里 |
| 7 层上下文自包含 | Agent 只读一个 story 文件即完成实现，未读 PRD/方案 |

## 验证二：经验飞轮（story 000.1 → 000.2）

story 000.1 完成时在 `Dev Agent Record` 沉淀 4 条**可传递经验**；story 000.2 的第④层
「上一个故事的经验」通过 `[Source:]` 直接引用它们，并在实现中真正用上：

```
story 000.1 · Dev Agent Record
  ├─ [坑]   csv.writer 行尾是 \r\n，行数用 splitlines()
  ├─ [模式] 导出列/金额格式化要复用，别各写各的
  ├─ [模式] query= 依赖注入测大数据量
  └─ [契约] export_orders 签名/返回契约已定，勿改
        │  （story 000.2 第④层引用）
        ▼
story 000.2 实现
  ├─ 一开始就用 splitlines()，未重踩坑 → test_applies_crlf_learning 固化
  ├─ 复用 build_csv/format_amount，未重造 → test_ac4 验证格式与同步完全一致
  ├─ 沿用 query= 注入测 5 万行
  └─ 只对 export.py 附加式重构，未改签名
        ▼
story 000.1 的 7 个测试重构后仍全绿（13/13）→ 红线"不破坏既有接口"量化成立
```

验证到的机制：
- **经验能跨 story 传递且被真正使用**（3 条经验各有对应测试/代码）。
- **传递避免重复踩坑**——`\r\n` 坑未重踩并加测试固化，即"每犯一个错就工程化一个解"。
- **传递促进复用**——复用 `build_csv` 而非重造，格式天然一致。
- **改动不破坏存量**——附加式重构后 story 000.1 的 7 测试仍全绿。
- **经验自我延续**——story 000.2 的 Record 写明"将作为下个 story 第④层来源"，飞轮可继续。

## 产物清单

```
demo-codebase/orders/     models·repository(既有,零改动) · export·export_task(两 story 产出)
demo-codebase/tests/      test_export(7) + test_export_task(6) = 13/13 绿
requirements/000-示例需求/stories/  000-1(done) → 000-2(done, ④层链到 000-1)
.claude/commands/dev-story.md       可复用的编码 Agent 驱动命令
```

## 最终测试结果

```
Ran 13 tests in ~0.11s
OK
```

## 结论

Harness 设计中**单点编码**与**经验飞轮**两大机制，已在真实、可复跑代码上验证成立。
下一步：接测试 Agent（②→③串联），见 `docs/03-测试Agent验证.md`。
