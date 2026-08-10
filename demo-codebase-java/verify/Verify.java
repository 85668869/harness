package com.acme.orders;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 零依赖自验证入口（本地无 Maven/JUnit 时用）。
 * 断言逻辑与 OrderExportServiceTest（JUnit 版）一致；javac 编译 + java 运行即可。
 * 有失败则 System.exit(1)。
 */
public class Verify {
    static int passed = 0, failed = 0;

    static void check(String name, boolean cond) {
        if (cond) { passed++; System.out.println("  ok   " + name); }
        else       { failed++; System.out.println("  FAIL " + name); }
    }

    static OrderExportService.QueryFn fakeQuery(int n) {
        return (filters, ownerId) -> {
            List<Order> list = new ArrayList<>(n);
            for (int i = 0; i < n; i++)
                list.add(new Order("N" + i, BigDecimal.ONE, LocalDateTime.of(2026, 7, 1, 0, 0), "paid",
                        ownerId == null ? 1 : ownerId));
            return list;
        };
    }

    static List<String> rows(String content) {
        List<String> out = new ArrayList<>();
        for (String l : content.split("\r\n")) if (!l.isEmpty()) out.add(l);
        return out;
    }

    public static void main(String[] args) {
        var svc = new OrderExportService(new OrderRepository());

        var r1 = svc.exportOrders(Map.of(), 1);
        check("ac1 row count matches filter", r1.mode().equals("sync") && r1.count() == 2 && rows(r1.content()).size() == 3);
        check("permission excludes others", !r1.content().contains("NO1003"));

        var r2 = svc.exportOrders(Map.of(), 999);
        check("ac2 empty result header only", r2.count() == 0 && rows(r2.content()).size() == 1
                && rows(r2.content()).get(0).equals(String.join(",", OrderExportService.EXPORT_COLUMNS)));

        check("constitution amount 6dp (999.999999)", svc.exportOrders(Map.of(), 2).content().contains("999.999999"));
        check("constitution amount 6dp (0.000000)", r1.content().contains("0.000000"));
        check("columns header", rows(r1.content()).get(0).equals(String.join(",", OrderExportService.EXPORT_COLUMNS)));

        boolean rejected = false;
        try { svc.exportOrders(Map.of(), 1, fakeQuery(100_001)); }
        catch (ExportRejectedException e) { rejected = true; }
        check("ac4 over hard limit rejected", rejected);

        var r3 = svc.exportOrders(Map.of(), 1, fakeQuery(10_001));
        check("ac3 over threshold async", r3.mode().equals("async") && r3.count() == 10_001 && r3.notifyChannel() != null);

        System.out.println("\n" + passed + " passed, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }
}
