# Story 000.2：异步导出任务落库 + 站内信通知

状态：done

> 承接 story 000.1 的异步分支（>1 万行转异步）。本 story 把"异步"从占位标识落地为：建任务 → 执行 → 生成文件 → 站内信通知。

## ① 故事本体
作为运营，当导出结果超过 1 万行时，我想系统自动建一个异步导出任务并在完成后站内信通知我，以便不必在页面干等。

### 验收标准（BDD）
1. Given 一个筛选条件，When 创建异步导出任务，Then 返回 task_id 且状态为 `queued`。
2. Given 一个 queued 任务，When 执行它，Then 生成完整 CSV、状态转 `done`、向发起人发一条站内信。
3. Given 任务属于 user=1，When 执行，Then 生成内容只含本人订单（复用数据权限）。
4. Given 任务执行完成，Then CSV 内容与同步导出格式一致（同表头、金额 6 位小数）。

## ② 开发护栏（不可协商）
- 技术栈：Python 3.11 标准库，**不引入第三方依赖**。
- 新增 `orders/export_task.py`；任务先用内存 store（实际接 DB/队列）。
- 站内信用内存列表 stub（实际接消息服务）。

## ③ 文件级情报
- 复用 `orders/export.py` 的导出列与金额格式化逻辑（见下 ④ 的契约与模式）。
- 复用 `orders/repository.py::query_orders`，勿改签名。
- 新增 `orders/export_task.py`、`tests/test_export_task.py`。
- **不能破坏**：`export_orders` 的现有签名与返回契约、story 000.1 的 7 个测试必须仍全绿。

## ④ 上一个故事的经验（引用自 story 000.1 · Dev Agent Record）
> [Source: requirements/000-示例需求/stories/000-1-batch-export.md#Dev Agent Record]
- **[契约]** `export_orders(...)` 返回契约已定，勿改；异步分支此前只返回 `{mode:"async"}` 占位，本 story 负责落地。
- **[坑]** `csv.writer` 默认行尾 `\r\n` → 行数用 `splitlines()`，勿用 `split("\n")`。**本 story 从一开始就这么写。**
- **[模式]** 导出列/金额格式化应复用，勿各写各的 → 本 story 复用 `export.py` 的公共 helper（必要时把 `_format_amount` 提为公共）。
- **[模式]** `query=` 依赖注入测大数据量 → 本 story 沿用。

## ⑤ Git 情报
- 上一次提交：新增 `orders/export.py` + 测试（story 000.1）。

## ⑥ 最新技术细节
- 内存 store 用模块级 dict；task_id 用递增序号（不依赖随机，便于测试复现）。

## ⑦ 项目持久上下文
- 参见 `.harness/constitution.md`：不破坏既有接口、测试背书变更、金额 DECIMAL(22,6)。

## 任务 / 子任务
- [X] 任务 1：把 `export.py` 的 CSV 生成与金额格式化提为公共 helper（`build_csv` / `format_amount`），保持 `export_orders` 行为不变
- [X] 任务 2：实现 `create_export_task` / `run_export_task` / `get_task`（AC #1、#2）
  - [X] 复用 `query_orders` + owner_id 数据权限（AC #3）
  - [X] 复用 `build_csv`，格式与同步一致（AC #4）
  - [X] 完成后向发起人发站内信（stub）
- [X] 任务 3：测试覆盖 AC #1–#4 + 复用带来的格式一致性 + 应用 `\r\n` 经验
- [X] 任务 4：跑全部测试，确认 story 000.1 的 7 个测试无回归

## Dev Notes
- 关键：应用 ④ 的经验，避免重踩 story 1 的坑、避免重复造格式化逻辑。

### References
- [Source: requirements/000-示例需求/stories/000-1-batch-export.md#Dev Agent Record]
- [Source: requirements/000-示例需求/spec.md#3. 功能需求]（FR-003 异步 + 通知）

## Dev Agent Record
### 使用模型
claude-opus-4-8（编码 Agent 角色）
### 调试日志引用
- 全量运行 `python3 -m unittest`：13/13 GREEN（story1 的 7 + story2 的 6），0.116s，无回归。
### 完成笔记
- **经验飞轮生效**：本 story 直接用了 story 000.1 的④层经验——
  - [坑] 从一开始就用 `splitlines()` 处理 `\r\n`，未重踩；并加 `test_applies_crlf_learning` 固化。
  - [模式] 复用 `build_csv` / `format_amount`，未重复造格式化逻辑；`test_ac4_format_identical_to_sync` 验证与同步导出完全一致。
  - [模式] 沿用 `query=` 依赖注入测 5 万行大数据量。
  - [契约] 未改 `export_orders` 签名；对 `export.py` 只做附加式重构（抽公共 helper）。
- story 000.1 的 7 个测试重构后仍全绿 → 印证红线"不破坏既有接口"。
### 文件清单（新建/修改）
- 新增 `demo-codebase/orders/export_task.py`
- 新增 `demo-codebase/tests/test_export_task.py`
- 重构 `demo-codebase/orders/export.py`（`_format_amount`→`format_amount` 公共化、抽 `build_csv`；行为不变）
- 本 story 完成笔记将作为下一个 story 的④层经验来源

## Definition of Done
- [X] 所有任务/子任务完成
- [X] 每条验收标准满足（AC #1–#4 各有测试）
- [X] 测试通过，无回归（含 story 000.1 全部 7 个测试，共 13/13）
- [X] 语法/质量检查通过（仅标准库）
- [X] File List 与 Dev Agent Record 已填
