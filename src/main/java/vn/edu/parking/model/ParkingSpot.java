package vn.edu.parking.model;

import java.time.LocalDateTime;

/**
 * Thông tin một vị trí đỗ xe và xe đang đỗ tại vị trí đó (nếu có).
 */
public class ParkingSpot {
    private int id;
    private String code;
    private String zone;
    private VehicleType vehicleType;
    private SpotStatus status;
    private boolean occupied;
    private String currentPlate;
    private String currentTicketCode;
    private Long currentSessionId;
    private LocalDateTime currentCheckin;

    public ParkingSpot() {
    }

    public ParkingSpot(int id, String code, String zone, VehicleType vehicleType, SpotStatus status, boolean occupied) {
        this.id = id;
        this.code = code;
        this.zone = zone;
        this.vehicleType = vehicleType;
        this.status = status;
        this.occupied = occupied;
    }

    public int getId() {
        return id;
    }

    public void setId(int id) {
        this.id = id;
    }

    public String getCode() {
        return code;
    }

    public void setCode(String code) {
        this.code = code;
    }

    public String getZone() {
        return zone;
    }

    public void setZone(String zone) {
        this.zone = zone;
    }

    public VehicleType getVehicleType() {
        return vehicleType;
    }

    public void setVehicleType(VehicleType vehicleType) {
        this.vehicleType = vehicleType;
    }

    public SpotStatus getStatus() {
        return status;
    }

    public void setStatus(SpotStatus status) {
        this.status = status;
    }

    public boolean isOccupied() {
        return occupied;
    }

    public void setOccupied(boolean occupied) {
        this.occupied = occupied;
    }

    public String getCurrentPlate() {
        return currentPlate;
    }

    public void setCurrentPlate(String currentPlate) {
        this.currentPlate = currentPlate;
    }

    public String getCurrentTicketCode() {
        return currentTicketCode;
    }

    public void setCurrentTicketCode(String currentTicketCode) {
        this.currentTicketCode = currentTicketCode;
    }

    public Long getCurrentSessionId() {
        return currentSessionId;
    }

    public void setCurrentSessionId(Long currentSessionId) {
        this.currentSessionId = currentSessionId;
    }

    public LocalDateTime getCurrentCheckin() {
        return currentCheckin;
    }

    public void setCurrentCheckin(LocalDateTime currentCheckin) {
        this.currentCheckin = currentCheckin;
    }
}
