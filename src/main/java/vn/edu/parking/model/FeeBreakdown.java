package vn.edu.parking.model;

/**
 * Chi tiết kết quả tính phí cho một lượt gửi xe.
 */
public record FeeBreakdown(
        long totalMinutes,
        long billableHours,
        long baseFee,
        long overnightFee,
        boolean dailyCapApplied,
        boolean monthlyPassApplied,
        long finalFee,
        String explanation
) {
}
