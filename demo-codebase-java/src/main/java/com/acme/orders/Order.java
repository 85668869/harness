package com.acme.orders;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 订单领域模型（既有代码，勿改）。amount 遵循宪法 DECIMAL(22,6)。 */
public record Order(
        String orderNo,
        BigDecimal amount,
        LocalDateTime createdAt,
        String status,      // paid / refunded / pending
        int ownerId         // 数据权限：订单归属的运营
) {}
