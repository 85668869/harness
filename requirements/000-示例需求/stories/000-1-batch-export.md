# Story 000.1：按筛选条件批量导出订单

状态：done

> 编码 Agent 的唯一输入。自包含全部必要上下文，不读整个 PRD/方案。

## ① 故事本体
作为运营，我想按当前筛选条件导出订单列表（CSV），以便离线对账。

### 验收标准（BDD）
1. Given owner=1 且无状态筛选，When 导出，Then 生成含该运营全部订单的 CSV（含表头）。
2. Given 结果为 0 行，When 导出，Then 返回仅含表头的空 CSV。
3. Given 结果 > 1 万行，When 导出，Then 转异步并返回站内信通知标识（不同步生成文件）。
4. Given 结果 > 10 万行，When 导出，Then 拒绝并提示缩小范围。

## ② 开发护栏（不可协商）
- 技术栈：Python 3.11；仅用标准库（`csv`、`io`、`decimal`），**不引入第三方依赖**。
- 架构约定：新增 `orders/export.py`；导出列固定为 `order_no, amount, created_at, status`。
- 数据契约：金额输出遵循宪法 `DECIMAL(22,6)` → 格式化为 6 位小数字符串。
- 阈值：同步上限 `SYNC_THRESHOLD=10000`，硬上限 `HARD_LIMIT=100000`。
- 安全：数据权限——只导出 `current_user_id` 本人可见订单。

## ③ 文件级情报
- 既有 `orders/repository.py::query_orders(filters=None, owner_id=None)` —— **复用它，勿改签名**。
- 既有 `orders/models.py::Order` —— 只读，勿改。
- 本 story 新增 `orders/export.py`，新增 `tests/test_export.py`。
- 不能破坏：`query_orders` 现有调用方（其它模块仍按原签名调用）。

## ④ 上一个故事的经验
（本需求首个 story，无。）

## ⑤ Git 情报
（demo 初始提交，无历史模式。）

## ⑥ 最新技术细节
- 标准库 `csv.writer` 写 `io.StringIO`；`decimal.Decimal` 格式化用 `f"{d:.6f}"`。

## ⑦ 项目持久上下文
- 参见 `.harness/constitution.md`：金额 DECIMAL(22,6)、禁止破坏既有接口、测试背书变更。

## 任务 / 子任务
- [X] 任务 1：实现 `export_orders(filters, current_user_id, *, query=None)`（AC #1、#2）
  - [X] 复用 `query_orders`，施加 owner_id 数据权限
  - [X] 生成含表头的 CSV，金额格式化 6 位小数
- [X] 任务 2：阈值分流（AC #3、#4）
  - [X] >10 万 → 拒绝（抛 `ExportRejected`）
  - [X] >1 万 → 返回异步 + 站内信标识
- [X] 任务 3：测试覆盖全部验收标准 + 宪法金额格式 + 数据权限

## Dev Notes
- 用依赖注入参数 `query=` 便于测试注入大数据量，避免造 10 万真实数据落库。
- 空结果也必须输出表头，保证下游解析稳定。

### References
- [Source: requirements/000-示例需求/spec.md#2. 用户场景与验收]
- [Source: .harness/constitution.md#数仓/工程规范约束]

## Dev Agent Record
### 使用模型
claude-opus-4-8（编码 Agent 角色）
### 调试日志引用
- 首次运行 `python3 -m unittest`：RED（`orders.export` 未实现，ModuleNotFoundError）。
- 实现 `export.py` 后：GREEN，7/7 通过，0.083s。
### 完成笔记
- 复用既有 `query_orders`，未改其签名；owner_id 施加数据权限（AC 权限）。
- 金额经 `Decimal(x):.6f` 格式化，满足宪法 DECIMAL(22,6)。
- 阈值分流：>10 万抛 `ExportRejected`，>1 万返回异步 + 站内信标识。
- 空结果输出仅含表头的 CSV，保证下游解析稳定。
- 用 `query=` 依赖注入在测试中模拟大数据量，未落库真实 10 万数据。

### 可传递经验（供后续 story 第④层引用）
- **[契约]** `export_orders(filters, current_user_id, *, query=None)` 已确立返回契约：
  同步 `{mode:"sync",count,filename,content}`；异步 `{mode:"async",count,notify}`；超限抛 `ExportRejected`。后续勿改此签名/契约。
- **[坑]** `csv.writer` 默认行尾为 `\r\n`：统计/解析行数用 `splitlines()`，勿用 `split("\n")`（会残留 `\r`）。
- **[模式]** 导出列由 `EXPORT_COLUMNS` 常量统一；金额格式化逻辑应复用，勿各写各的。
- **[模式]** `query=` 依赖注入是测大数据量的标准手法，后续 story 沿用。
### 文件清单（新建/修改）
- 新增 `demo-codebase/orders/export.py`
- 新增 `demo-codebase/tests/test_export.py`
- 未修改既有 `orders/models.py`、`orders/repository.py`（红线：不破坏既有接口）

## Definition of Done
- [X] 所有任务/子任务完成
- [X] 每条验收标准满足（AC #1–#4 各有对应测试）
- [X] 测试通过，无回归（7/7 GREEN）
- [X] 语法/质量检查通过（仅标准库，无第三方依赖）
- [X] File List 与 Dev Agent Record 已填
