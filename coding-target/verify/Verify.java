import java.math.BigDecimal;

/** 验收测试（预写死）：编码 Agent 产出的 MoneyFormatter 必须让全部断言通过。 */
public class Verify {
    static int pass = 0, fail = 0;
    static void eq(String name, String got, String want) {
        if (want.equals(got)) { pass++; System.out.println("  ok   " + name); }
        else { fail++; System.out.println("  FAIL " + name + "  got=" + got + " want=" + want); }
    }
    public static void main(String[] a) {
        eq("format 12.5",        MoneyFormatter.format(new BigDecimal("12.5")),       "12.500000");
        eq("format 0",           MoneyFormatter.format(new BigDecimal("0")),          "0.000000");
        eq("format 999.999999",  MoneyFormatter.format(new BigDecimal("999.999999")), "999.999999");
        eq("format 1.0000009",   MoneyFormatter.format(new BigDecimal("1.0000009")),  "1.000001");
        eq("csvRow",             MoneyFormatter.csvRow("NO1", new BigDecimal("12.5"), "paid"), "NO1,12.500000,paid");
        System.out.println(pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}
