# 编码任务：MoneyFormatter

实现默认包（无 package）下的类 `MoneyFormatter`，放在 `src/MoneyFormatter.java`，仅用 JDK 标准库：

- `static String format(java.math.BigDecimal amount)`：返回金额的 DECIMAL(22,6) 表示——**恰好 6 位小数，HALF_EVEN 舍入**。
- `static String csvRow(String orderNo, java.math.BigDecimal amount, String status)`：返回 `orderNo + "," + format(amount) + "," + status`。

必须让 `verify/Verify.java` 里的全部断言通过。
