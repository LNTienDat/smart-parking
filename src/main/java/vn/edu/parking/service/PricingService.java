package vn.edu.parking.service;

import vn.edu.parking.model.FeeBreakdown;
import vn.edu.parking.model.PricingRule;
import vn.edu.parking.util.FormatUtil;
import vn.edu.parking.util.Amounts;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

/**
 * Động cơ tính phí đỗ xe thông minh: hỗ trợ phút miễn phí đầu, làm tròn giờ, phụ thu qua đêm, trần ngày và vé tháng.
 */
public class PricingService {

    public FeeBreakdown calculate(LocalDateTime in, LocalDateTime out, PricingRule rule, boolean isMonthlyPass) {
        if (in == null || out == null || out.isBefore(in)) {
            throw new IllegalArgumentException("Thời gian vào/ra không hợp lệ.");
        }
        Duration duration = Duration.between(in, out);
        long wholeMinutes = duration.toMinutes();
        long totalMinutes = Math.max(1, wholeMinutes
                + (duration.compareTo(Duration.ofMinutes(wholeMinutes)) > 0 ? 1 : 0));

        if (isMonthlyPass) {
            return new FeeBreakdown(
                    totalMinutes,
                    0,
                    0,
                    0,
                    false,
                    true,
                    0,
                    "Miễn phí lượt gửi (Xe sử dụng vé tháng còn hiệu lực)"
            );
        }

        if (rule.getFreeMinutes() > 0 && totalMinutes <= rule.getFreeMinutes()) {
            return new FeeBreakdown(
                    totalMinutes,
                    0,
                    0,
                    0,
                    false,
                    false,
                    0,
                    "Miễn phí trong " + rule.getFreeMinutes() + " phút đầu tiên"
            );
        }

        long billableHours = Math.max(1, (totalMinutes + 59) / 60);
        long baseFee = Amounts.multiply(billableHours, rule.getHourlyRate());

        long nights = Math.max(0, ChronoUnit.DAYS.between(in.toLocalDate(), out.toLocalDate()));
        long overnightFee = Amounts.multiply(nights, Math.max(0, rule.getOvernightSurcharge()));

        long total = Amounts.add(baseFee, overnightFee);
        boolean capApplied = false;
        if (rule.getDailyCap() > 0) {
            long days = Math.max(1, (billableHours + 23) / 24);
            long maxAllowed = Amounts.multiply(days, rule.getDailyCap());
            if (total > maxAllowed) {
                total = maxAllowed;
                capApplied = true;
            }
        }

        StringBuilder explanation = new StringBuilder();
        explanation.append(billableHours).append(" giờ x ").append(FormatUtil.money(rule.getHourlyRate()));
        if (overnightFee > 0) {
            explanation.append(" + phụ thu qua đêm (").append(nights).append(" đêm): ")
                    .append(FormatUtil.money(overnightFee));
        }
        if (capApplied) {
            explanation.append(" (đã áp dụng mức trần ngày ").append(FormatUtil.money(rule.getDailyCap())).append("/ngày)");
        }

        return new FeeBreakdown(
                totalMinutes,
                billableHours,
                baseFee,
                overnightFee,
                capApplied,
                false,
                total,
                explanation.toString()
        );
    }
}
