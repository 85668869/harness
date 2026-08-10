package com.acme.orders;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 订单数据访问（既有代码）。export 需复用本接口，勿改其签名。 */
public class OrderRepository {

    // 模拟已有数据源（实际接 DB/服务）
    private static final List<Order> SEED = List.of(
            new Order("NO1001", new BigDecimal("12.5"),        LocalDateTime.of(2026, 7, 1, 10, 0), "paid",     1),
            new Order("NO1002", new BigDecimal("0"),           LocalDateTime.of(2026, 7, 2, 11, 0), "refunded", 1),
            new Order("NO1003", new BigDecimal("999.999999"),  LocalDateTime.of(2026, 7, 3, 9, 0),  "paid",     2)
    );

    /** 按 filters 过滤；ownerId 非空时施加数据权限。既有接口，签名不可变更。 */
    public List<Order> queryOrders(Map<String, String> filters, Integer ownerId) {
        List<Order> result = new ArrayList<>(SEED);
        if (ownerId != null) {
            result.removeIf(o -> o.ownerId() != ownerId);
        }
        String status = filters == null ? null : filters.get("status");
        if (status != null) {
            result.removeIf(o -> !o.status().equals(status));
        }
        return result;
    }
}
