package com.acme.orders;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 订单批量导出（Story 000.1 的 Java 产出）。
 * 复用 OrderRepository.queryOrders，不改其签名；金额遵循宪法 DECIMAL(22,6)。
 * 逻辑与 Python 版 export.py 一致。
 */
public class OrderExportService {

    public static final int SYNC_THRESHOLD = 10_000;   // 超过则转异步
    public static final int HARD_LIMIT = 100_000;      // 超过则拒绝
    public static final List<String> EXPORT_COLUMNS = List.of("order_no", "amount", "created_at", "status");

    /** 查询函数式接口，便于测试注入大数据量（沿用 Python 版 query= 依赖注入模式）。 */
    @FunctionalInterface
    public interface QueryFn {
        List<Order> query(Map<String, String> filters, Integer ownerId);
    }

    /** 导出结果。mode="sync" 带 content；mode="async" 带 notify。 */
    public record ExportResult(String mode, int count, String filename, String content, String notifyChannel) {
        static ExportResult sync(int count, String content) {
            return new ExportResult("sync", count, "orders_export.csv", content, null);
        }
        static ExportResult async(int count) {
            return new ExportResult("async", count, null, null, "站内信");
        }
    }

    private final QueryFn defaultQuery;

    public OrderExportService(OrderRepository repository) {
        this.defaultQuery = repository::queryOrders;
    }

    /** 宪法：金额统一 DECIMAL(22,6)。公共 helper，供导出各处复用。 */
    public static String formatAmount(BigDecimal amount) {
        return amount.setScale(6, RoundingMode.HALF_EVEN).toPlainString();
    }

    /** 构造 CSV（含表头）。注意行尾用 \r\n（对齐 Python csv 行为）。 */
    public static String buildCsv(List<Order> orders) {
        StringBuilder sb = new StringBuilder();
        sb.append(String.join(",", EXPORT_COLUMNS)).append("\r\n");
        for (Order o : orders) {
            sb.append(o.orderNo()).append(',')
              .append(formatAmount(o.amount())).append(',')
              .append(o.createdAt().toString()).append(',')
              .append(o.status()).append("\r\n");
        }
        return sb.toString();
    }

    public ExportResult exportOrders(Map<String, String> filters, int currentUserId) {
        return exportOrders(filters, currentUserId, defaultQuery);
    }

    /** 按筛选条件导出当前用户可见订单；query 可注入。 */
    public ExportResult exportOrders(Map<String, String> filters, int currentUserId, QueryFn query) {
        // 数据权限：只查本人可见订单
        List<Order> orders = query.query(filters, currentUserId);
        int count = orders.size();

        if (count > HARD_LIMIT) {
            throw new ExportRejectedException("结果 " + count + " 行超过上限 " + HARD_LIMIT + "，请缩小筛选范围");
        }
        if (count > SYNC_THRESHOLD) {
            return ExportResult.async(count);
        }
        return ExportResult.sync(count, buildCsv(orders));
    }
}
