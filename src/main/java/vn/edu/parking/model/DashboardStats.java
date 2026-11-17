package vn.edu.parking.model;

import java.time.LocalDate;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Tổng hợp số liệu thống kê hiển thị trên Dashboard.
 */
public class DashboardStats {
    private int totalSpots;
    private int availableSpots;
    private int occupiedSpots;
    private int reservedSpots;
    private int maintenanceSpots;
    private int parkedCount;
    private long todayRevenue;
    private long monthRevenue;
    private int activeMonthlyPasses;
    private Map<LocalDate, Long> dailyRevenues = new LinkedHashMap<>();
    private Map<VehicleType, int[]> occupancyByType = new EnumMap<>(VehicleType.class);
    private Map<String, int[]> zoneStats = new LinkedHashMap<>();

    public int getTotalSpots() {
        return totalSpots;
    }

    public void setTotalSpots(int totalSpots) {
        this.totalSpots = totalSpots;
    }

    public int getAvailableSpots() {
        return availableSpots;
    }

    public void setAvailableSpots(int availableSpots) {
        this.availableSpots = availableSpots;
    }

    public int getOccupiedSpots() {
        return occupiedSpots;
    }

    public void setOccupiedSpots(int occupiedSpots) {
        this.occupiedSpots = occupiedSpots;
    }

    public int getReservedSpots() {
        return reservedSpots;
    }

    public void setReservedSpots(int reservedSpots) {
        this.reservedSpots = reservedSpots;
    }

    public int getMaintenanceSpots() {
        return maintenanceSpots;
    }

    public void setMaintenanceSpots(int maintenanceSpots) {
        this.maintenanceSpots = maintenanceSpots;
    }

    public int getParkedCount() {
        return parkedCount;
    }

    public void setParkedCount(int parkedCount) {
        this.parkedCount = parkedCount;
    }

    public long getTodayRevenue() {
        return todayRevenue;
    }

    public void setTodayRevenue(long todayRevenue) {
        this.todayRevenue = todayRevenue;
    }

    public long getMonthRevenue() {
        return monthRevenue;
    }

    public void setMonthRevenue(long monthRevenue) {
        this.monthRevenue = monthRevenue;
    }

    public int getActiveMonthlyPasses() {
        return activeMonthlyPasses;
    }

    public void setActiveMonthlyPasses(int activeMonthlyPasses) {
        this.activeMonthlyPasses = activeMonthlyPasses;
    }

    public Map<LocalDate, Long> getDailyRevenues() {
        return dailyRevenues;
    }

    public void setDailyRevenues(Map<LocalDate, Long> dailyRevenues) {
        this.dailyRevenues = dailyRevenues;
    }

    public Map<VehicleType, int[]> getOccupancyByType() {
        return occupancyByType;
    }

    public void setOccupancyByType(Map<VehicleType, int[]> occupancyByType) {
        this.occupancyByType = occupancyByType;
    }

    public Map<String, int[]> getZoneStats() {
        return zoneStats;
    }

    public void setZoneStats(Map<String, int[]> zoneStats) {
        this.zoneStats = zoneStats;
    }
}
