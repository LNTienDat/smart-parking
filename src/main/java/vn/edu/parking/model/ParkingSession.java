package vn.edu.parking.model;

import java.time.LocalDateTime;

/**
 * Thông tin một lượt gửi xe (vào/ra).
 */
public class ParkingSession {
    private long id;
    private String ticketCode;
    private String plate;
    private VehicleType vehicleType;
    private int spotId;
    private String spotCode;
    private String zone;
    private LocalDateTime checkin;
    private LocalDateTime checkout;
    private long fee;
    private String status;
    private boolean monthlyPass;
    private String paymentMethod;
    private String operatorIn;
    private String operatorOut;
    private String note;

    public long getId() {
        return id;
    }

    public void setId(long id) {
        this.id = id;
    }

    public String getTicketCode() {
        return ticketCode;
    }

    public void setTicketCode(String ticketCode) {
        this.ticketCode = ticketCode;
    }

    public String getPlate() {
        return plate;
    }

    public void setPlate(String plate) {
        this.plate = plate;
    }

    public VehicleType getVehicleType() {
        return vehicleType;
    }

    public void setVehicleType(VehicleType vehicleType) {
        this.vehicleType = vehicleType;
    }

    public int getSpotId() {
        return spotId;
    }

    public void setSpotId(int spotId) {
        this.spotId = spotId;
    }

    public String getSpotCode() {
        return spotCode;
    }

    public void setSpotCode(String spotCode) {
        this.spotCode = spotCode;
    }

    public String getZone() {
        return zone;
    }

    public void setZone(String zone) {
        this.zone = zone;
    }

    public LocalDateTime getCheckin() {
        return checkin;
    }

    public void setCheckin(LocalDateTime checkin) {
        this.checkin = checkin;
    }

    public LocalDateTime getCheckout() {
        return checkout;
    }

    public void setCheckout(LocalDateTime checkout) {
        this.checkout = checkout;
    }

    public long getFee() {
        return fee;
    }

    public void setFee(long fee) {
        this.fee = fee;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public boolean isMonthlyPass() {
        return monthlyPass;
    }

    public void setMonthlyPass(boolean monthlyPass) {
        this.monthlyPass = monthlyPass;
    }

    public String getPaymentMethod() {
        return paymentMethod;
    }

    public void setPaymentMethod(String paymentMethod) {
        this.paymentMethod = paymentMethod;
    }

    public String getOperatorIn() {
        return operatorIn;
    }

    public void setOperatorIn(String operatorIn) {
        this.operatorIn = operatorIn;
    }

    public String getOperatorOut() {
        return operatorOut;
    }

    public void setOperatorOut(String operatorOut) {
        this.operatorOut = operatorOut;
    }

    public String getNote() {
        return note;
    }

    public void setNote(String note) {
        this.note = note;
    }

    public boolean isParked() {
        return "PARKED".equalsIgnoreCase(status);
    }
}
