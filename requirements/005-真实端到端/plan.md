# 技术方案：金额格式化工具

## 1. 概述

本方案实现一个轻量金额格式化工具，提供 `DECIMAL(22,6)` 格式（6 位小数、HALF_EVEN 舍入）的金额格式化与 CSV 行拼接功能。基于现有 `verify/` 目录下的测试代码与 `story.md` 接口声明，无需新建模块。

## 2. 架构决策

- **单类实现**：所有功能封装在一个工具类 `MoneyFormatter` 中，存放于 `verify/` 同级目录（或已有的 `src/` 下），避免引入额外依赖 [Source: spec.md#1]。
- **方法静态化**：符合 `story.md` 中 `static` 签名约定，调用方直接 `MoneyFormatter.format(...)` 即可。
- **复用 `java.math.BigDecimal`**：不引入第三方 JSON/格式化库，利用 JDK 内置 API 实现舍入与格式化 [Source: verify/Verify.java:5-13]。

## 3. 数据模型

无需新增数据库表或持久化实体。仅涉及 `BigDecimal`、`String` 内存操作。

## 4. 接口契约

### 4.1 `format`

```
public static String format(java.math.BigDecimal amount)
```

- **输入**：`amount`，非 null（若出现 null 则抛出 `IllegalArgumentException`，由上层保证非 null 传入）。
- **处理**：
  1. 以 `HALF_EVEN` 模式设置 `amount.setScale(6, RoundingMode.HALF_EVEN)`。
  2. 调用 `toPlainString()` 获取无科学计数法字符串。
- **输出**：恰好 6 位小数的字符串，如 `"12.500000"`。
- **覆盖 Spec**：`FR-001`、`SC-001` [Source: spec.md#6, spec.md#11].

### 4.2 `csvRow`

```
public static String csvRow(String orderNo, java.math.BigDecimal amount, String status)
```

- **输入**：`orderNo`、`amount`、`status`，均非 null。
- **处理**：返回 `orderNo + "," + format(amount) + "," + status`
- **输出**：如 `"NO1,12.500000,paid"`。
- **覆盖 Spec**：`FR-002`、`SC-002` [Source: spec.md#7, spec.md#12].

## 5. 测试策略

| 测试用例 | 输入 | 预期输出 | 对应 Spec |
|---------|------|----------|-----------|
| T1 | format(12.5) | "12.500000" | SC-001 |
| T2 | format(0) | "0.000000" | SC-001 |
| T3 | format(999.999999) | "999.999999" | SC-001 |
| T4 | format(1.0000009) | "1.000001" (HALF_EVEN 舍入) | SC-001 |
| T5 | csvRow("NO1", 12.5, "paid") | "NO1,12.500000,paid" | SC-002 |

测试可直接放入 `verify/Verify.java` 或独立测试类，采用 `eq(...)` 断言匹配 [Source: verify/Verify.java:10-14].

## 6. 风险与缓解

| 风险 | 影响 | 缓解措施 |
|------|------|----------|
| HALF_EVEN 结果不符合预期 | 功能不达标 | 严格遵守 `BigDecimal.setScale(6, RoundingMode.HALF_EVEN)` 实现，用 SC-001 中 T4 验证 |
| 科学记数法出现在输出中 | 格式错误 | 使用 `toPlainString()` 避免科学计数法 |
| null 输入导致 NPE | 运行时异常 | 方法签名中声明非 null，测试覆盖 null 分支（可选防御性 if+throw） |
| 现有代码库冲突 | 编译失败 | 确认 `MoneyFormatter` 未在项目其他位置定义，若冲突则调整包名或类名 |

## 7. 未决项

- **包路径**：`MoneyFormatter` 放置于哪个包下？建议 `com.example.format`（或已有公共工具包），需确认项目现有包结构。
- **类名唯一性**：需确认项目中尚无同名工具类 [Source: 现有代码库中未发现 `MoneyFormatter` 定义，但扫描范围有限]。

## 8. 宪法合规检查

| 原则 | 检查项 | 状态 |
|------|--------|------|
| Human-in-the-loop | 本方案仅设计阶段，不涉及自动上线 | ✅ 未触发 |
| 禁止编造 | 所有接口/字段标注来源 | ✅ 见第4/5节出处标注 |
| 职责边界 | 本方案不包含代码实现 | ✅ 仅方案设计 |
| 测试背书 | 测试用例明确列举 | ✅ 第5节 |
| Spec 文件驱动 | 覆盖 FR-001、FR-002、SC-001、SC-002 | ✅ 全部覆盖 |