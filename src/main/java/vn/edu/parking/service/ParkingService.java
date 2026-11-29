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
import vn.edu.parking.util.Amounts;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Clock;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.Locale;

/**
 * Nghiệp vụ cốt lõi điều phối nhận xe, trả xe, phân chỗ thông minh và quản lý vé tháng.
 */
public class ParkingService {
    private final ConnectionFactory factory;
    private final SpotDao spotDao;
    private final SessionDao sessionDao;
    private final PricingDao pricingDao;
    private final MonthlyPassDao monthlyPassDao;
    private final AuditLogDao auditLogDao;
    private final PricingService pricingService;
    private final Clock clock;

    public record CheckInResult(ParkingSession session, MonthlyPass matchedPass) {
    }

    public record CheckOutResult(ParkingSession session, FeeBreakdown breakdown) {
    }

    public ParkingService(ConnectionFactory factory, SpotDao spotDao, SessionDao sessionDao,
                          PricingDao pricingDao, MonthlyPassDao monthlyPassDao,
                          AuditLogDao auditLogDao, PricingService pricingService) {
        this(factory, spotDao, sessionDao, pricingDao, monthlyPassDao, auditLogDao, pricingService, Clock.systemDefaultZone());
    }

    public ParkingService(ConnectionFactory factory, SpotDao spotDao, SessionDao sessionDao,
                          PricingDao pricingDao, MonthlyPassDao monthlyPassDao,
                          AuditLogDao auditLogDao, PricingService pricingService, Clock clock) {
        this.factory = factory;
        this.spotDao = spotDao;
        this.sessionDao = sessionDao;
        this.pricingDao = pricingDao;
        this.monthlyPassDao = monthlyPassDao;
        this.auditLogDao = auditLogDao;
        this.pricingService = pricingService;
        this.clock = Objects.requireNonNull(clock);
    }

    public CheckInResult checkIn(String rawPlate, VehicleType type, Integer manualSpotId,
                                 String operatorUsername, String note) throws SQLException {
        String plate = FormatUtil.normalizePlate(rawPlate);
        if (!FormatUtil.isValidPlate(plate)) {
            throw new IllegalArgumentException("Biển số cần có cả chữ và số, gồm 4–15 ký tự; cho phép dấu cách, chấm hoặc gạch ngang.");
        }
        if (note != null && note.length() > 255) throw new IllegalArgumentException("Ghi chú tối đa 255 ký tự.");

        try (Connection c = factory.getConnection()) {
            c.setAutoCommit(false);
            try {
                factory.lockForWrite(c);
                LocalDateTime now = LocalDateTime.now(clock);
                spotDao.synchronizeReservations(c, now.toLocalDate(), null);
                if (sessionDao.hasActiveSessionForPlateForUpdate(c, plate)) {
                    throw new IllegalArgumentException("Xe biển số " + plate + " hiện đã ở trong bãi.");
                }

                MonthlyPass pass = monthlyPassDao.findActivePassForPlate(c, plate, now.toLocalDate());
                VehicleType effectiveType = type != null ? type : (pass != null ? pass.getVehicleType() : VehicleType.MOTORBIKE);
                if (pass != null && pass.getVehicleType() != effectiveType) {
                    throw new IllegalArgumentException("Vé tháng của biển số này dành cho "
                            + pass.getVehicleType().getLabel() + ". Vui lòng chọn đúng loại xe.");
                }

                ParkingSpot chosenSpot = resolveSpotForCheckIn(c, effectiveType, manualSpotId, pass);
                if (!spotDao.markOccupied(c, chosenSpot.getId())) {
                    throw new IllegalStateException("Vị trí " + chosenSpot.getCode() + " vừa được xe khác sử dụng. Vui lòng thử lại.");
                }

                ParkingSession session = new ParkingSession();
                String ticket;
                do { ticket = generateTicketCode(now); } while (sessionDao.ticketExists(c, ticket));
                session.setTicketCode(ticket);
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
            boolean isPass = pass != null && pass.getVehicleType() == session.getVehicleType();
            return pricingService.calculate(session.getCheckin(), atTime, rule, isPass);
        }
    }

    public CheckOutResult checkOut(long sessionId, String paymentMethod, String operatorUsername) throws SQLException {
        return checkOut(sessionId, paymentMethod, operatorUsername, null);
    }

    public CheckOutResult checkOut(long sessionId, String paymentMethod, String operatorUsername, Long expectedFee) throws SQLException {
        String method = (paymentMethod == null || paymentMethod.isBlank()) ? "Tiền mặt" : paymentMethod.trim();

        try (Connection c = factory.getConnection()) {
            c.setAutoCommit(false);
            try {
                factory.lockForWrite(c);
                // Tính thời điểm sau khi lấy khóa, tránh dùng giờ cũ khi phải chờ giao dịch khác.
                LocalDateTime now = LocalDateTime.now(clock);
                ParkingSession session = sessionDao.findActiveByIdForUpdate(c, sessionId);
                if (session == null) {
                    throw new IllegalStateException("Không tìm thấy lượt gửi đang hoạt động (có thể xe đã được lấy trước đó).");
                }

                MonthlyPass activePass = monthlyPassDao.findActivePassForPlate(c, session.getPlate(), now.toLocalDate());
                boolean isMonthly = activePass != null && activePass.getVehicleType() == session.getVehicleType();
                PricingRule rule = pricingDao.findByType(c, session.getVehicleType());
                FeeBreakdown breakdown = pricingService.calculate(session.getCheckin(), now, rule, isMonthly);
                if (expectedFee != null && expectedFee.longValue() != breakdown.finalFee()) {
                    throw new FeeChangedException(session, breakdown);
                }
                if (!isMonthly && !"Tiền mặt".equals(method) && !"Chuyển khoản QR".equals(method)) {
                    throw new IllegalArgumentException("Phương thức thanh toán không hợp lệ.");
                }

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
            return monthlyPassDao.findActivePassForPlate(c, normalized, LocalDate.now(clock));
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
        if (ownerName.trim().length() > 100 || (phone != null && phone.trim().length() > 20)) {
            throw new IllegalArgumentException("Tên chủ xe tối đa 100 ký tự; số điện thoại tối đa 20 ký tự.");
        }
        if (months < 1 || months > 24) {
            throw new IllegalArgumentException("Thời hạn đăng ký phải từ 1 đến 24 tháng.");
        }
        if (type == null || startDate == null) {
            throw new IllegalArgumentException("Vui lòng chọn loại xe và ngày bắt đầu.");
        }

        LocalDate endDate = startDate.plusMonths(months).minusDays(1);

        MonthlyPass pass = new MonthlyPass();
        pass.setPlate(plate);
        pass.setVehicleType(type);
        pass.setOwnerName(ownerName.trim());
        pass.setPhone(phone != null ? phone.trim() : "");
        pass.setStartDate(startDate);
        pass.setEndDate(endDate);
        pass.setAssignedSpotId(assignedSpotId);
        pass.setActive(true);

        int id = inTransaction(c -> {
            PricingRule rule = pricingDao.findByType(c, type);
            pass.setFeePaid(Amounts.multiply(rule.getMonthlyPrice(), months));
            validatePassReservation(c, pass);
            int createdId = monthlyPassDao.createPass(c, pass);
            monthlyPassDao.recordPayment(c, createdId, pass.getFeePaid(), LocalDateTime.now(clock), "REGISTER");
            if (assignedSpotId != null) {
                spotDao.synchronizeReservations(c, LocalDate.now(clock), assignedSpotId);
            }
            return createdId;
        });
        auditLogDao.log(operator, "REGISTER_PASS",
                "Đăng ký vé tháng " + months + " tháng cho " + plate + " - Phí: " + FormatUtil.money(pass.getFeePaid()));
        return id;
    }

    public void renewMonthlyPass(MonthlyPass pass, int months, String operator) throws SQLException {
        if (months < 1 || months > 24) {
            throw new IllegalArgumentException("Số tháng gia hạn phải từ 1 đến 24.");
        }
        LocalDate newEnd = inTransaction(c -> {
            MonthlyPass current = loadPassForUpdate(c, pass.getId());
            PricingRule rule = pricingDao.findByType(c, current.getVehicleType());
            long fee = Amounts.multiply(rule.getMonthlyPrice(), months);
            Amounts.add(current.getFeePaid(), fee);
            LocalDate today = LocalDate.now(clock);
            LocalDate baseStart = current.getEndDate().isBefore(today) ? today : current.getStartDate();
            LocalDate end;
            if (current.getEndDate().isBefore(today)) {
                end = today.plusMonths(months).minusDays(1);
            } else {
                end = extendPassEndDate(baseStart, current.getEndDate(), months);
            }
            current.setStartDate(baseStart);
            current.setEndDate(end);
            validatePassReservation(c, current);
            monthlyPassDao.renewPass(c, current.getId(), baseStart, end, fee);
            monthlyPassDao.recordPayment(c, current.getId(), fee, LocalDateTime.now(clock), "RENEW");
            if (current.getAssignedSpotId() != null) {
                spotDao.synchronizeReservations(c, today, current.getAssignedSpotId());
            }
            return end;
        });
        auditLogDao.log(operator, "RENEW_PASS",
                "Gia hạn vé tháng " + pass.getPlate() + " thêm " + months + " tháng -> hết hạn " + FormatUtil.date(newEnd));
    }

    public DashboardStats getDashboardStats() throws SQLException {
        synchronizeReservations();
        return sessionDao.loadDashboardStats();
    }

    public long getMonthlyPassPaymentRevenue(LocalDate from, LocalDate to, VehicleType type, String keyword) throws SQLException {
        return sessionDao.sumMonthlyPassPaymentRevenue(from, to, type, keyword);
    }

    public List<ParkingSpot> getAllSpots() throws SQLException {
        synchronizeReservations();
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
        savePricingRules(List.of(rule), operator);
    }

    public void savePricingRules(List<PricingRule> rules, String operator) throws SQLException {
        if (rules == null || rules.isEmpty()) throw new IllegalArgumentException("Chưa có bảng giá để lưu.");
        for (PricingRule rule : rules) {
            if (rule == null || rule.getVehicleType() == null) throw new IllegalArgumentException("Vui lòng chọn loại xe.");
            if (rule.getHourlyRate() < 0 || rule.getFreeMinutes() < 0 || rule.getOvernightSurcharge() < 0
                    || rule.getDailyCap() < 0 || rule.getMonthlyPrice() < 0) {
                throw new IllegalArgumentException("Các mức giá và thời gian không được âm.");
            }
        }
        inTransaction(c -> {
            for (PricingRule rule : rules) pricingDao.saveRule(c, rule);
            return null;
        });
        for (PricingRule rule : rules) {
            auditLogDao.log(operator, "UPDATE_PRICING",
                    "Cập nhật giá " + rule.getVehicleType().getLabel() + ": " + FormatUtil.money(rule.getHourlyRate()) + "/giờ");
        }
    }

    public void createSpot(String code, String zone, VehicleType type, String operator) throws SQLException {
        if (type == null) throw new IllegalArgumentException("Vui lòng chọn loại xe.");
        if (code == null || !code.trim().matches("[A-Za-z0-9-]{2,10}")) {
            throw new IllegalArgumentException("Mã vị trí gồm 2–10 ký tự chữ, số hoặc gạch ngang.");
        }
        if (zone == null || zone.isBlank()) {
            zone = type.getDefaultZone();
        }
        if (zone.trim().length() > 40) throw new IllegalArgumentException("Khu vực tối đa 40 ký tự.");
        spotDao.createSpot(code, zone, type);
        auditLogDao.log(operator, "CREATE_SPOT", "Thêm vị trí " + code.trim().toUpperCase() + " (" + zone + ")");
    }

    public void changeSpotStatus(int spotId, String code, SpotStatus newStatus, String operator) throws SQLException {
        spotDao.updateSpotStatus(spotId, newStatus);
        auditLogDao.log(operator, "UPDATE_SPOT", "Đổi trạng thái ô " + code + " -> " + newStatus.getLabel());
    }

    public void updateSpotDetails(int spotId, String code, String zone, VehicleType type, String operator) throws SQLException {
        if (type == null) throw new IllegalArgumentException("Vui lòng chọn loại xe.");
        if (zone == null || zone.isBlank()) {
            zone = type.getDefaultZone();
        }
        if (zone.trim().length() > 40) throw new IllegalArgumentException("Khu vực tối đa 40 ký tự.");
        spotDao.updateSpotDetails(spotId, zone, type);
        auditLogDao.log(operator, "EDIT_SPOT", "Cập nhật ô " + code + " -> " + zone.trim() + " (" + type.getLabel() + ")");
    }

    public void toggleMonthlyPassActive(MonthlyPass pass, boolean nextActive, String operator) throws SQLException {
        inTransaction(c -> {
            MonthlyPass current = loadPassForUpdate(c, pass.getId());
            LocalDate today = LocalDate.now(clock);
            if (nextActive && !current.getEndDate().isBefore(today)) {
                validatePassReservation(c, current);
            }
            monthlyPassDao.setActive(c, current.getId(), nextActive);
            if (current.getAssignedSpotId() != null) {
                spotDao.synchronizeReservations(c, today, current.getAssignedSpotId());
            }
            return null;
        });
        auditLogDao.log(operator, nextActive ? "ACTIVATE_PASS" : "LOCK_PASS",
                (nextActive ? "Mở khóa" : "Khóa") + " vé tháng xe " + pass.getPlate());
    }

    public void deleteSpot(int spotId, String code, String operator) throws SQLException {
        spotDao.deleteSpot(spotId);
        auditLogDao.log(operator, "DELETE_SPOT", "Xóa vị trí " + code);
    }

    private MonthlyPass loadPassForUpdate(Connection c, int passId) throws SQLException {
        MonthlyPass current = monthlyPassDao.findById(c, passId, false);
        if (current == null) throw new IllegalArgumentException("Vé tháng không còn tồn tại.");
        // Mọi thao tác trên cùng ô đều khóa ô trước khi cập nhật vé.
        if (current.getAssignedSpotId() != null) {
            spotDao.findByIdForUpdate(c, current.getAssignedSpotId());
        }
        current = monthlyPassDao.findById(c, passId, true);
        if (current == null) throw new IllegalArgumentException("Vé tháng không còn tồn tại.");
        return current;
    }

    private void validatePassReservation(Connection c, MonthlyPass pass) throws SQLException {
        if (pass.getAssignedSpotId() != null) {
            ParkingSpot spot = spotDao.findByIdForUpdate(c, pass.getAssignedSpotId());
            if (spot == null || spot.getStatus() == SpotStatus.MAINTENANCE) {
                throw new IllegalStateException("Ô cố định không tồn tại hoặc đang bảo trì.");
            }
            if (spot.getVehicleType() != pass.getVehicleType()) {
                throw new IllegalArgumentException("Loại xe không phù hợp với ô cố định " + spot.getCode() + ".");
            }
            if (spot.isOccupied() && !sessionDao.hasActiveSessionAtSpotForPlate(c, spot.getId(), pass.getPlate())) {
                throw new IllegalStateException("Ô " + spot.getCode() + " đang có xe khác sử dụng.");
            }
            if (monthlyPassDao.hasOverlappingPass(c, pass, true)) {
                throw new IllegalStateException("Ô " + spot.getCode()
                        + " đã được gán cho vé tháng khác trong thời hạn này. Vui lòng chọn ô khác.");
            }
        }
        if (monthlyPassDao.hasOverlappingPass(c, pass, false)) {
            throw new IllegalStateException("Biển số này đã có vé tháng khác trong cùng thời hạn.");
        }
    }

    private void synchronizeReservations() throws SQLException {
        inTransaction(c -> {
            spotDao.synchronizeReservations(c, LocalDate.now(clock), null);
            return null;
        });
    }

    @FunctionalInterface
    private interface SqlWork<T> { T run(Connection c) throws SQLException; }

    private <T> T inTransaction(SqlWork<T> work) throws SQLException {
        return factory.inWriteTransaction(work::run);
    }

    private static LocalDate extendPassEndDate(LocalDate startDate, LocalDate oldEnd, int addMonths) {
        long approx = java.time.temporal.ChronoUnit.MONTHS.between(startDate, oldEnd.plusDays(1));
        for (long m = Math.max(1, approx); m <= approx + 2; m++) {
            if (startDate.plusMonths(m).minusDays(1).equals(oldEnd)) {
                return startDate.plusMonths(m + addMonths).minusDays(1);
            }
        }
        return oldEnd.plusDays(1).plusMonths(addMonths).minusDays(1);
    }

    private String generateTicketCode(LocalDateTime now) {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 16).toUpperCase(Locale.ROOT);
        return "SP-" + now.format(DateTimeFormatter.ofPattern("yyMMdd")) + "-" + suffix;
    }
}
