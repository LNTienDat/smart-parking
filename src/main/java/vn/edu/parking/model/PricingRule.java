package vn.edu.parking.model;

/**
 * Cấu hình biểu giá gửi xe theo loại phương tiện.
 */
public class PricingRule {
    private VehicleType vehicleType;
    private long hourlyRate;
    private int freeMinutes;
    private long overnightSurcharge;
    private long monthlyPrice;

    public PricingRule() {
    }

    public PricingRule(VehicleType vehicleType, long hourlyRate, int freeMinutes,
                       long overnightSurcharge, long monthlyPrice) {
        this.vehicleType = vehicleType;
        this.hourlyRate = hourlyRate;
        this.freeMinutes = freeMinutes;
        this.overnightSurcharge = overnightSurcharge;
        this.monthlyPrice = monthlyPrice;
    }

    public VehicleType getVehicleType() {
        return vehicleType;
    }

    public void setVehicleType(VehicleType vehicleType) {
        this.vehicleType = vehicleType;
    }

    public long getHourlyRate() {
        return hourlyRate;
    }

    public void setHourlyRate(long hourlyRate) {
        this.hourlyRate = hourlyRate;
    }

    public int getFreeMinutes() {
        return freeMinutes;
    }

    public void setFreeMinutes(int freeMinutes) {
        this.freeMinutes = freeMinutes;
    }

    public long getOvernightSurcharge() {
        return overnightSurcharge;
    }

    public void setOvernightSurcharge(long overnightSurcharge) {
        this.overnightSurcharge = overnightSurcharge;
    }

    public long getMonthlyPrice() {
        return monthlyPrice;
    }

    public void setMonthlyPrice(long monthlyPrice) {
        this.monthlyPrice = monthlyPrice;
    }
}
