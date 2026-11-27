package vn.edu.parking.service;

import vn.edu.parking.config.ConnectionFactory;
import vn.edu.parking.dao.AuditLogDao;
import vn.edu.parking.dao.MonthlyPassDao;
import vn.edu.parking.dao.PricingDao;
import vn.edu.parking.dao.SessionDao;
import vn.edu.parking.dao.SpotDao;
import vn.edu.parking.model.DashboardStats;
import vn.edu.parking.model.FeeBreakdown;
import vn.edu.parking.model.MonthlyPass;
import vn.edu.parking.model.ParkingSession;
import vn.edu.parking.model.ParkingSpot;
import vn.edu.parking.model.PricingRule;
import vn.edu.parking.model.SpotStatus;
import vn.edu.parking.model.VehicleType;
import vn.edu.parking.util.FormatUtil;

import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Nghiệp vụ cốt lõi điều phối nhận xe, trả xe, phân chỗ thông minh và quản lý vé tháng.
 */
public class ParkingService {
    private static final String TICKET_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final ConnectionFactory factory;
    private final SpotDao spotDao;
    private final SessionDao sessionDao;
    private final PricingDao pricingDao;
    private final MonthlyPassDao monthlyPassDao;
    private final AuditLogDao auditLogDao;
    private final PricingService pricingService;

    public record CheckInResult(ParkingSession session, MonthlyPass matchedPass) {
    }

    public record CheckOutResult(ParkingSession session, FeeBreakdown breakdown) {
    }

    public ParkingService(ConnectionFactory factory, SpotDao spotDao, SessionDao sessionDao,
                          PricingDao pricingDao, MonthlyPassDao monthlyPassDao,
                          AuditLogDao auditLogDao, PricingService pricingService) {
        this.factory = factory;
        this.spotDao = spotDao;
        this.sessionDao = sessionDao;
        this.pricingDao = pricingDao;
        this.monthlyPassDao = monthlyPassDao;
        this.auditLogDao = auditLogDao;
        this.pricingService = pricingService;
    }

    public CheckInResult checkIn(String rawPlate, VehicleType type, Integer manualSpotId,
                                 String operatorUsername, String note) throws SQLException {
        String plate = FormatUtil.normalizePlate(rawPlate);
        if (!FormatUtil.isValidPlate(plate)) {
            throw new IllegalArgumentException("Biển số cần có 4–15 ký tự chữ, số, dấu cách, chấm hoặc gạch ngang.");
        }

        LocalDateTime now = LocalDateTime.now();
        spotDao.releaseExpiredReservedSpots(now.toLocalDate());
        try (Connection c = factory.getConnection()) {
            c.setAutoCommit(false);
            try {
                if (sessionDao.hasActiveSessionForPlateForUpdate(c, plate)) {
                    throw new IllegalArgumentException("Xe biển số " + plate + " hiện đã ở trong bãi.");
                }

                MonthlyPass matchedPass = monthlyPassDao.findActivePassForPlate(c, plate, now.toLocalDate());
                VehicleType effectiveType = type != null ? type : (matchedPass != null ? matchedPass.getVehicleType() : VehicleType.MOTORBIKE);
                MonthlyPass pass = (matchedPass != null && matchedPass.getVehicleType() == effectiveType) ? matchedPass : null;

                ParkingSpot chosenSpot = resolveSpotForCheckIn(c, effectiveType, manualSpotId, pass);
                if (!spotDao.markOccupied(c, chosenSpot.getId())) {
                    throw new IllegalStateException("Vị trí " + chosenSpot.getCode() + " vừa được xe khác sử dụng. Vui lòng thử lại.");
                }

                ParkingSession session = new ParkingSession();
                session.setTicketCode(generateTicketCode(now));
                session.setPlate(plate);
                session.setVehicleType(effectiveType);
                session.setSpotId(chosenSpot.getId());
                session.setSpotCode(chosenSpot.getCode());
                session.setZone(chosenSpot.getZone());
                session.setCheckin(now);
                session.setStatus("PARKED");
                session.setMonthlyPass(pass != null);
                session.setPaymentMethod(pass != null ? "Vé tháng" : "Tiền mặt");
                session.setOperatorIn(operatorUsername);
                session.setNote(note);

                long id = sessionDao.insertSession(c, session);
                session.setId(id);

                c.commit();
                auditLogDao.log(operatorUsername, "CHECK_IN",
                        "Nhận xe " + plate + " (" + effectiveType.getLabel() + ") vào ô " + chosenSpot.getCode()
                                + (pass != null ? " [Vé tháng]" : ""));
                return new CheckInResult(session, pass);
            } catch (Exception e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(true);
            }
        }
    }

    private ParkingSpot resolveSpotForCheckIn(Connection c, VehicleType type, Integer manualSpotId, MonthlyPass pass)
            throws SQLException {
        if (manualSpotId != null) {
            ParkingSpot spot = spotDao.findAvailableSpotForUpdate(c, type, manualSpotId);
            if (spot == null) {
                throw new IllegalStateException("Vị trí đã chọn không còn trống hoặc đang bảo trì.");
            }
            if (spot.getStatus() == SpotStatus.RESERVED
                    && (pass == null || !Objects.equals(pass.getAssignedSpotId(), manualSpotId))) {
                throw new IllegalStateException("Vị trí " + spot.getCode() + " đã được giữ cố định cho khách vé tháng khác.");
            }
            return spot;
        }

        // Ưu tiên chỗ cố định của khách vé tháng nếu còn trống/đang giữ chỗ
        if (pass != null && pass.getAssignedSpotId() != null && pass.getVehicleType() == type) {
            ParkingSpot preferred = spotDao.findAvailableSpotForUpdate(c, type, pass.getAssignedSpotId());
            if (preferred != null) {
                return preferred;
            }
        }

        ParkingSpot autoSpot = spotDao.findAvailableSpotForUpdate(c, type, null);
        if (autoSpot == null) {
            throw new IllegalStateException("Bãi đã hết chỗ trống cho " + type.getLabel().toLowerCase() + ".");
        }
        return autoSpot;
    }

    public FeeBreakdown previewFee(ParkingSession session, LocalDateTime atTime) throws SQLException {
        try (Connection c = factory.getConnection()) {
            PricingRule rule = pricingDao.findByType(c, session.getVehicleType());
            MonthlyPass pass = monthlyPassDao.findActivePassForPlate(c, session.getPlate(), atTime.toLocalDate());
            boolean isPass = session.isMonthlyPass() || (pass != null && pass.getVehicleType() == session.getVehicleType());
            return pricingService.calculate(session.getCheckin(), atTime, rule, isPass);
        }
    }

    public CheckOutResult checkOut(long sessionId, String paymentMethod, String operatorUsername) throws SQLException {
        LocalDateTime now = LocalDateTime.now();
        String method = (paymentMethod == null || paymentMethod.isBlank()) ? "Tiền mặt" : paymentMethod.trim();

        try (Connection c = factory.getConnection()) {
            c.setAutoCommit(false);
            try {
                ParkingSession session = sessionDao.findActiveByIdForUpdate(c, sessionId);
                if (session == null) {
                    throw new IllegalStateException("Không tìm thấy lượt gửi đang hoạt động (có thể xe đã được lấy trước đó).");
                }

                MonthlyPass activePass = monthlyPassDao.findActivePassForPlate(c, session.getPlate(), now.toLocalDate());
                boolean isMonthly = session.isMonthlyPass()
                        || (activePass != null && activePass.getVehicleType() == session.getVehicleType());
                PricingRule rule = pricingDao.findByType(c, session.getVehicleType());
                FeeBreakdown breakdown = pricingService.calculate(session.getCheckin(), now, rule, isMonthly);

                String effectiveMethod = isMonthly ? "Vé tháng" : method;
                if (!sessionDao.completeSession(c, sessionId, now, breakdown.finalFee(), isMonthly, effectiveMethod, operatorUsername)) {
                    throw new IllegalStateException("Lượt gửi đã được xử lý trước đó.");
                }

                boolean keepReserved = monthlyPassDao.hasActivePassAssignedToSpot(c, session.getSpotId(), now.toLocalDate());
                spotDao.releaseSpot(c, session.getSpotId(), keepReserved ? SpotStatus.RESERVED : SpotStatus.AVAILABLE);

                session.setCheckout(now);
                session.setFee(breakdown.finalFee());
                session.setStatus("COMPLETED");
                session.setMonthlyPass(isMonthly);
                session.setPaymentMethod(effectiveMethod);
                session.setOperatorOut(operatorUsername);

                c.commit();
                auditLogDao.log(operatorUsername, "CHECK_OUT",
                        "Trả xe " + session.getPlate() + " tại ô " + session.getSpotCode()
                                + " - Phí: " + FormatUtil.money(breakdown.finalFee()) + " (" + effectiveMethod + ")");
                return new CheckOutResult(session, breakdown);
            } catch (Exception e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(true);
            }
        }
    }

    public MonthlyPass findActivePassForPlate(String plate) throws SQLException {
        String normalized = FormatUtil.normalizePlate(plate);
        if (normalized.isEmpty()) {
            return null;
        }
        try (Connection c = factory.getConnection()) {
            return monthlyPassDao.findActivePassForPlate(c, normalized, LocalDate.now());
        }
    }

    public int registerMonthlyPass(String rawPlate, VehicleType type, String ownerName, String phone,
                                   LocalDate startDate, int months, Integer assignedSpotId, String operator) throws SQLException {
        String plate = FormatUtil.normalizePlate(rawPlate);
        if (!FormatUtil.isValidPlate(plate)) {
            throw new IllegalArgumentException("Biển số không hợp lệ.");
        }
        if (ownerName == null || ownerName.isBlank()) {
            throw new IllegalArgumentException("Vui lòng nhập họ tên chủ xe.");
        }
        if (months < 1 || months > 24) {
            throw new IllegalArgumentException("Thời hạn đăng ký phải từ 1 đến 24 tháng.");
        }

        try (Connection c = factory.getConnection()) {
            MonthlyPass existing = monthlyPassDao.findActivePassForPlate(c, plate, LocalDate.now());
            if (existing != null) {
                throw new IllegalArgumentException("Biển số " + plate + " đã có vé tháng còn hiệu lực. Vui lòng dùng chức năng Gia hạn vé.");
            }
            if (assignedSpotId != null && monthlyPassDao.hasActivePassAssignedToSpot(c, assignedSpotId, LocalDate.now())) {
                throw new IllegalArgumentException("Vị trí đã chọn đang được gán cho một vé tháng khác.");
            }
        }

        Map<VehicleType, PricingRule> rules = pricingDao.findAllMap();
        PricingRule rule = rules.getOrDefault(type, PricingDao.defaultRuleFor(type));
        long totalFee = rule.getMonthlyPrice() * months;
        LocalDate endDate = startDate.plusMonths(months).minusDays(1);

        MonthlyPass pass = new MonthlyPass();
        pass.setPlate(plate);
        pass.setVehicleType(type);
        pass.setOwnerName(ownerName.trim());
        pass.setPhone(phone != null ? phone.trim() : "");
        pass.setStartDate(startDate);
        pass.setEndDate(endDate);
        pass.setAssignedSpotId(assignedSpotId);
        pass.setFeePaid(totalFee);
        pass.setActive(true);

        int id = monthlyPassDao.createPass(pass);
        if (assignedSpotId != null) {
            ParkingSpot spot = spotDao.findById(assignedSpotId);
            if (spot != null && !spot.isOccupied() && spot.getStatus() == SpotStatus.AVAILABLE) {
                spotDao.updateSpotStatus(assignedSpotId, SpotStatus.RESERVED);
            }
        }
        auditLogDao.log(operator, "REGISTER_PASS",
                "Đăng ký vé tháng " + months + " tháng cho " + plate + " - Phí: " + FormatUtil.money(totalFee));
        return id;
    }

    public void renewMonthlyPass(MonthlyPass pass, int months, String operator) throws SQLException {
        if (months < 1 || months > 24) {
            throw new IllegalArgumentException("Số tháng gia hạn phải từ 1 đến 24.");
        }
        Map<VehicleType, PricingRule> rules = pricingDao.findAllMap();
        PricingRule rule = rules.getOrDefault(pass.getVehicleType(), PricingDao.defaultRuleFor(pass.getVehicleType()));
        long fee = rule.getMonthlyPrice() * months;

        LocalDate today = LocalDate.now();
        try (Connection c = factory.getConnection()) {
            MonthlyPass existing = monthlyPassDao.findActivePassForPlate(c, pass.getPlate(), today);
            if (existing != null && existing.getId() != pass.getId()) {
                throw new IllegalStateException("Biển số " + pass.getPlate() + " đã có một vé tháng khác đang hoạt động.");
            }
            if (pass.getAssignedSpotId() != null
                    && monthlyPassDao.hasOtherActivePassAssignedToSpot(c, pass.getAssignedSpotId(), pass.getId(), today)) {
                throw new IllegalStateException("Ô cố định " + pass.getAssignedSpotCode() + " hiện đã được gán cho vé tháng khác.");
            }
        }

        LocalDate baseStart = pass.getEndDate().isBefore(today) ? today : pass.getStartDate();
        LocalDate newEnd = pass.getEndDate().isBefore(today)
                ? today.plusMonths(months).minusDays(1)
                : pass.getEndDate().plusMonths(months);

        monthlyPassDao.renewPass(pass.getId(), baseStart, newEnd, fee);
        if (pass.getAssignedSpotId() != null) {
            ParkingSpot spot = spotDao.findById(pass.getAssignedSpotId());
            if (spot != null && !spot.isOccupied() && spot.getStatus() == SpotStatus.AVAILABLE) {
                spotDao.updateSpotStatus(spot.getId(), SpotStatus.RESERVED);
            }
        }
        auditLogDao.log(operator, "RENEW_PASS",
                "Gia hạn vé tháng " + pass.getPlate() + " thêm " + months + " tháng -> hết hạn " + FormatUtil.date(newEnd));
    }

    public DashboardStats getDashboardStats() throws SQLException {
        spotDao.releaseExpiredReservedSpots(LocalDate.now());
        return sessionDao.loadDashboardStats();
    }

    public List<ParkingSpot> getAllSpots() throws SQLException {
        spotDao.releaseExpiredReservedSpots(LocalDate.now());
        return spotDao.findAllWithOccupancy();
    }

    public List<ParkingSession> getActiveSessions(String keyword, VehicleType typeFilter) throws SQLException {
        return sessionDao.findActiveSessions(keyword, typeFilter);
    }

    public ParkingSession findActiveByPlateOrTicket(String keyword) throws SQLException {
        return sessionDao.findActiveByPlateOrTicket(keyword);
    }

    public List<ParkingSession> searchHistory(LocalDate from, LocalDate to, VehicleType type,
                                              String status, String keyword) throws SQLException {
        return sessionDao.searchHistory(from, to, type, status, keyword);
    }

    public Map<VehicleType, PricingRule> getPricingRules() throws SQLException {
        return pricingDao.findAllMap();
    }

    public void savePricingRule(PricingRule rule, String operator) throws SQLException {
        if (rule.getHourlyRate() < 0 || rule.getFreeMinutes() < 0 || rule.getOvernightSurcharge() < 0
                || rule.getDailyCap() < 0 || rule.getMonthlyPrice() < 0) {
            throw new IllegalArgumentException("Các mức giá và thời gian không được âm.");
        }
        pricingDao.saveRule(rule);
        auditLogDao.log(operator, "UPDATE_PRICING",
                "Cập nhật giá " + rule.getVehicleType().getLabel() + ": " + FormatUtil.money(rule.getHourlyRate()) + "/giờ");
    }

    public void createSpot(String code, String zone, VehicleType type, String operator) throws SQLException {
        if (code == null || !code.trim().matches("[A-Za-z0-9-]{2,10}")) {
            throw new IllegalArgumentException("Mã vị trí gồm 2–10 ký tự chữ, số hoặc gạch ngang.");
        }
        if (zone == null || zone.isBlank()) {
            zone = type.getDefaultZone();
        }
        spotDao.createSpot(code, zone, type);
        auditLogDao.log(operator, "CREATE_SPOT", "Thêm vị trí " + code.trim().toUpperCase() + " (" + zone + ")");
    }

    public void changeSpotStatus(int spotId, String code, SpotStatus newStatus, String operator) throws SQLException {
        spotDao.updateSpotStatus(spotId, newStatus);
        auditLogDao.log(operator, "UPDATE_SPOT", "Đổi trạng thái ô " + code + " -> " + newStatus.getLabel());
    }

    public void updateSpotDetails(int spotId, String code, String zone, VehicleType type, String operator) throws SQLException {
        if (zone == null || zone.isBlank()) {
            zone = type.getDefaultZone();
        }
        spotDao.updateSpotDetails(spotId, zone, type);
        auditLogDao.log(operator, "EDIT_SPOT", "Cập nhật ô " + code + " -> " + zone.trim() + " (" + type.getLabel() + ")");
    }

    public void toggleMonthlyPassActive(MonthlyPass pass, boolean nextActive, String operator) throws SQLException {
        LocalDate today = LocalDate.now();
        try (Connection c = factory.getConnection()) {
            if (nextActive) {
                MonthlyPass existing = monthlyPassDao.findActivePassForPlate(c, pass.getPlate(), today);
                if (existing != null && existing.getId() != pass.getId()) {
                    throw new IllegalStateException("Biển số " + pass.getPlate() + " đã có vé tháng khác đang hoạt động.");
                }
                if (pass.getAssignedSpotId() != null
                        && monthlyPassDao.hasOtherActivePassAssignedToSpot(c, pass.getAssignedSpotId(), pass.getId(), today)) {
                    throw new IllegalStateException("Không thể mở khóa: Ô cố định " + pass.getAssignedSpotCode() + " đã được gán cho vé tháng khác.");
                }
            }
            monthlyPassDao.setActive(pass.getId(), nextActive);
            if (pass.getAssignedSpotId() != null) {
                ParkingSpot spot = spotDao.findById(pass.getAssignedSpotId());
                if (spot != null && !spot.isOccupied()) {
                    if (nextActive && pass.getEndDate() != null && !pass.getEndDate().isBefore(today)) {
                        if (spot.getStatus() == SpotStatus.AVAILABLE) {
                            spotDao.updateSpotStatus(spot.getId(), SpotStatus.RESERVED);
                        }
                    } else if (!nextActive) {
                        boolean stillReserved = monthlyPassDao.hasActivePassAssignedToSpot(c, spot.getId(), today);
                        if (!stillReserved && spot.getStatus() == SpotStatus.RESERVED) {
                            spotDao.updateSpotStatus(spot.getId(), SpotStatus.AVAILABLE);
                        }
                    }
                }
            }
        }
        auditLogDao.log(operator, nextActive ? "ACTIVATE_PASS" : "LOCK_PASS",
                (nextActive ? "Mở khóa" : "Khóa") + " vé tháng xe " + pass.getPlate());
    }

    public void deleteSpot(int spotId, String code, String operator) throws SQLException {
        spotDao.deleteSpot(spotId);
        auditLogDao.log(operator, "DELETE_SPOT", "Xóa vị trí " + code);
    }

    private String generateTicketCode(LocalDateTime now) {
        StringBuilder suffix = new StringBuilder(4);
        for (int i = 0; i < 4; i++) {
            suffix.append(TICKET_CHARS.charAt(RANDOM.nextInt(TICKET_CHARS.length())));
        }
        return "SP-" + now.format(DateTimeFormatter.ofPattern("yyMMdd")) + "-" + suffix;
    }
}
