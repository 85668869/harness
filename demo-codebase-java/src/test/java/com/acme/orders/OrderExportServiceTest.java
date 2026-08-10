package com.acme.orders;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Story 000.1（Java 版）测试：覆盖全部验收标准 + 宪法金额格式 + 数据权限。 */
class OrderExportServiceTest {

    private final OrderExportService svc = new OrderExportService(new OrderRepository());

    private static OrderExportService.QueryFn fakeQuery(int n) {
        return (filters, ownerId) -> {
            List<Order> list = new ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                list.add(new Order("N" + i, BigDecimal.ONE, LocalDateTime.of(2026, 7, 1, 0, 0), "paid",
                        ownerId == null ? 1 : ownerId));
            }
            return list;
        };
    }

    private static List<String> rows(String content) {
        List<String> out = new ArrayList<>();
        for (String l : content.split("\r\n")) {
            if (!l.isEmpty()) out.add(l);
        }
        return out;
    }

    @Test void ac1_rowCountMatchesFilter() {
        var r = svc.exportOrders(Map.of(), 1);
        assertEquals("sync", r.mode());
        assertEquals(2, r.count());
        assertEquals(1 + 2, rows(r.content()).size());   // 表头 + 2 行 (SC-002)
    }

    @Test void permissionExcludesOthers() {
        assertFalse(svc.exportOrders(Map.of(), 1).content().contains("NO1003")); // 属 owner=2
    }

    @Test void ac2_emptyResultHeaderOnly() {
        var r = svc.exportOrders(Map.of(), 999);
        assertEquals(0, r.count());
        var rows = rows(r.content());
        assertEquals(1, rows.size());
        assertEquals(String.join(",", OrderExportService.EXPORT_COLUMNS), rows.get(0));
    }

    @Test void constitutionAmount6Decimals() {
        assertTrue(svc.exportOrders(Map.of(), 2).content().contains("999.999999"));
        assertTrue(svc.exportOrders(Map.of(), 1).content().contains("0.000000"));
    }

    @Test void columnsHeader() {
        assertEquals(String.join(",", OrderExportService.EXPORT_COLUMNS),
                rows(svc.exportOrders(Map.of(), 1).content()).get(0));
    }

    @Test void ac4_overHardLimitRejected() {
        assertThrows(ExportRejectedException.class,
                () -> svc.exportOrders(Map.of(), 1, fakeQuery(100_001)));
    }

    @Test void ac3_overThresholdAsync() {
        var r = svc.exportOrders(Map.of(), 1, fakeQuery(10_001));
        assertEquals("async", r.mode());
        assertEquals(10_001, r.count());
        assertNotNull(r.notifyChannel());
    }
}
