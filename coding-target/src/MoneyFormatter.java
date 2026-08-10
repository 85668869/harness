import java.math.BigDecimal;
import java.math.RoundingMode;

public class MoneyFormatter {
    public static String format(java.math.BigDecimal amount) {
        return amount.setScale(6, RoundingMode.HALF_EVEN).toPlainString();
    }

    public static String csvRow(String orderNo, java.math.BigDecimal amount, String status) {
        return orderNo + "," + format(amount) + "," + status;
    }
}
