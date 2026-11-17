package vn.edu.parking.model;

import java.time.LocalDate;

/**
 * Thông tin thẻ/vé tháng của khách hàng gửi xe cố định.
 */
public class MonthlyPass {
    private int id;
    private String plate;
    private VehicleType vehicleType;
    private String ownerName;
    private String phone;
    private LocalDate startDate;
    private LocalDate endDate;
    private Integer assignedSpotId;
    private String assignedSpotCode;
    private long feePaid;
    private boolean active;

    public int getId() {
        return id;
    }

    public void setId(int id) {
        this.id = id;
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

    public String getOwnerName() {
        return ownerName;
    }

    public void setOwnerName(String ownerName) {
        this.ownerName = ownerName;
    }

    public String getPhone() {
        return phone;
    }

    public void setPhone(String phone) {
        this.phone = phone;
    }

    public LocalDate getStartDate() {
        return startDate;
    }

    public void setStartDate(LocalDate startDate) {
        this.startDate = startDate;
    }

    public LocalDate getEndDate() {
        return endDate;
    }

    public void setEndDate(LocalDate endDate) {
        this.endDate = endDate;
    }

    public Integer getAssignedSpotId() {
        return assignedSpotId;
    }

    public void setAssignedSpotId(Integer assignedSpotId) {
        this.assignedSpotId = assignedSpotId;
    }

    public String getAssignedSpotCode() {
        return assignedSpotCode;
    }

    public void setAssignedSpotCode(String assignedSpotCode) {
        this.assignedSpotCode = assignedSpotCode;
    }

    public long getFeePaid() {
        return feePaid;
    }

    public void setFeePaid(long feePaid) {
        this.feePaid = feePaid;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    public boolean isValidOn(LocalDate date) {
        return active && startDate != null && endDate != null
                && !date.isBefore(startDate) && !date.isAfter(endDate);
    }
}
