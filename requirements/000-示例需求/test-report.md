# 测试报告：需求 000（批量导出订单）

> 由**独立测试 Agent** 产出（生成/评估分离）。编码 Agent 未参与本报告。
> 复跑：`cd demo-codebase && python3 -m unittest discover -s tests -t .`

## 一、运行结果

```
Ran 18 tests   OK (expected failures=1)
```

| 来源 | 用例数 | 结果 |
|---|---|---|
| 编码 Agent 自测（story 000.1） | 7 | 全绿 |
| 编码 Agent 自测（story 000.2） | 6 | 全绿 |
| **测试 Agent 独立补测**（本轮） | 5 | 4 绿 + 1 预期失败 |

## 二、独立补测覆盖了哪些编码 Agent 漏掉的点

| # | 补测点 | 类型 | 结果 |
|---|---|---|---|
| 1 | 筛选条件（status）透传导出 | 集成 | ✅ 通过 |
| 2 | 阈值边界：恰好 1 万走同步 | 边界值 | ✅ 通过 |
| 3 | 负金额（退款）格式化 | 异常分支 | ✅ 通过 |
| 4 | 金额是四舍五入而非截断（行为刻画） | 契约 | ✅ 通过（但见 F-2） |
| 5 | export_orders 异步判定接上 export_task | 集成 | ❌ 预期失败（见 F-1） |

编码 Agent 的自测只覆盖了各自 story 声明的验收标准；上述边界与集成路径此前无人覆盖。

## 三、Findings（只报告，不修 —— 交回编码 Agent / 澄清）

### F-1 · 集成缺口（高）：异步判定未接上任务系统
- **现象**：`export_orders` 判定 `count > 1万` 时仅返回占位 `{mode:"async", notify}`，
  **并未调用 `export_task.create_export_task`**。端到端上，大结果集导出不会真正建任务、不会通知。
- **证据**：`tests/test_edge_cases.py::test_integration_async_wired_to_task`（当前预期失败）。
- **成因**：story 000.1 与 000.2 分别交付，二者的衔接无人负责——单元测试各自绿，集成未打通。
- **归属**：编码 Agent。**处置**：建议开 story 000.3「打通 export_orders 异步分支 → export_task」，
  完成后移除该用例的 `@expectedFailure` 标记（届时会变为 unexpected success，即信号"缺口已补"）。
- **红线遵守**：测试 Agent 未擅自修改 `export_orders`（只测不修）。

### F-2 · 需求歧义（中）：金额舍入方向未定义 → NEEDS-CLARIFICATION
- **现象**：`format_amount` 用 `Decimal:.6f`，默认银行家舍入（ROUND_HALF_EVEN）。
  money 场景对"精确 .5"的处理（四舍五入 HALF_UP / 截断 / 银行家舍入）通常需明确。
- **证据**：`test_amount_is_rounded_not_truncated`（确认是"进位"而非"截断"）。
- **归属**：澄清员 / 产品。**处置**：回到 clarify 补一条口径，再据此固化测试。

## 四、结论与交回

- 功能主干（同步导出、权限、格式、异步任务落库）**测试通过，质量达标**。
- 存在 1 个集成缺口（F-1）与 1 个需求歧义（F-2），已**归因并交回**，未擅自修复。
- 建议流程：F-2 先 clarify → 与 F-1 合并为 story 000.3 由编码 Agent 处理 → 再回本环节复测。
