package vn.edu.parking;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import vn.edu.parking.config.*;
import vn.edu.parking.dao.*;
import vn.edu.parking.model.*;
import vn.edu.parking.service.*;
import vn.edu.parking.ui.SmartGatePanel;

import javax.swing.*;
import java.lang.reflect.Field;
import java.sql.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

class ParkingRegressionTest {
    private ConnectionFactory factory;
    private SpotDao spots;
    private MonthlyPassDao passes;
    private ParkingService service;

    @BeforeEach
    void setUp() throws Exception {
        factory = new ConnectionFactory(new DatabaseConfig(
                "jdbc:h2:mem:regression_" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1", "sa", ""));
        new DatabaseInitializer(factory).initialize();
        spots = new SpotDao(factory);
        passes = new MonthlyPassDao(factory);
        service = new ParkingService(factory, spots, new SessionDao(factory), new PricingDao(factory),
                passes, new AuditLogDao(factory), new PricingService());
    }

    @AfterEach
    void closeDatabase() throws Exception {
        try (Connection c = factory.getConnection(); Statement s = c.createStatement()) {
            s.execute("SHUTDOWN");
        }
    }

    private int spotId(String code) throws Exception {
        return spots.findAllWithOccupancy().stream().filter(s -> s.getCode().equals(code))
                .findFirst().orElseThrow().getId();
    }

    private MonthlyPass register(String plate, VehicleType type, Integer spot) throws Exception {
        service.registerMonthlyPass(plate, type, "Khách kiểm thử", "", LocalDate.now(), 1, spot, "admin");
        return passes.findAll(plate).get(0);
    }

    private void sql(String query) throws Exception {
        try (Connection c = factory.getConnection(); Statement s = c.createStatement()) {
            s.executeUpdate(query);
        }
    }

    @Test
    void rejectsWrongVehicleTypeForMonthlyPassWithoutOccupyingAnySpot() throws Exception {
        register("59A1-111.11", VehicleType.MOTORBIKE, null);
        assertThrows(IllegalArgumentException.class, () -> service.checkIn(
                "59A111111", VehicleType.CAR, null, "admin", ""));
        assertEquals(0, service.getDashboardStats().getParkedCount());
        var in = service.checkIn("59A111111", VehicleType.MOTORBIKE, null, "admin", "");
        assertTrue(in.session().isMonthlyPass());
        assertEquals(0, service.checkOut(in.session().getId(), "Tiền mặt", "admin").session().getFee());
    }

    @Test
    void passOfAnotherVehicleTypeCannotWaiveAnExistingCasualSession() throws Exception {
        var in = service.checkIn("51H-888.88", VehicleType.CAR, null, "admin", "");
        register("51H-888.88", VehicleType.MOTORBIKE, null);
        assertFalse(service.previewFee(in.session(), LocalDateTime.now()).monthlyPassApplied());
        assertEquals(20_000, service.checkOut(in.session().getId(), "Tiền mặt", "admin").session().getFee());
    }

    @Test
    void passOwnerCanRenewWhileTheirOwnVehicleOccupiesAssignedSpot() throws Exception {
        int id = spotId("O01");
        var pass = register("51H-999.99", VehicleType.CAR, id);
        var in = service.checkIn(pass.getPlate(), VehicleType.CAR, id, "admin", "");
        service.renewMonthlyPass(pass, 1, "admin");
        assertTrue(spots.findById(id).isOccupied());
        assertEquals(pass.getEndDate().plusMonths(1), passes.findAll(pass.getPlate()).get(0).getEndDate());
        service.checkOut(in.session().getId(), "Tiền mặt", "admin");
        assertEquals(SpotStatus.RESERVED, spots.findById(id).getStatus());
    }

    @Test
    void normalizedPlatePreventsDuplicateAndFindsExistingData() throws Exception {
        var in = service.checkIn("59A1-123.45", VehicleType.MOTORBIKE, null, "admin", "");
        assertThrows(IllegalArgumentException.class, () -> service.checkIn(
                "59a1 12345", VehicleType.MOTORBIKE, null, "admin", ""));
        assertEquals(in.session().getId(), service.findActiveByPlateOrTicket("59A112345").getId());
        assertEquals(in.session().getId(), service.findActiveByPlateOrTicket(in.session().getTicketCode()).getId());
        assertEquals(1, service.getActiveSessions("59A112345", null).size());
        assertEquals(1, service.searchHistory(null, null, null, "ALL", "59A112345").size());
        assertEquals(1, service.getDashboardStats().getParkedCount());
    }

    @Test
    void renewalOfLockedPassRestoresReservation() throws Exception {
        int id = spotId("O01");
        var pass = register("51H-222.22", VehicleType.CAR, id);
        service.toggleMonthlyPassActive(pass, false, "admin");
        service.renewMonthlyPass(pass, 1, "admin");
        assertTrue(passes.findAll(pass.getPlate()).get(0).isActive());
        assertEquals(SpotStatus.RESERVED, spots.findById(id).getStatus());
        assertThrows(IllegalStateException.class, () -> service.checkIn(
                "51H-333.33", VehicleType.CAR, id, "admin", ""));
    }

    @Test
    void unlockingConflictingPassFailsAndRollsBack() throws Exception {
        int id = spotId("O01");
        var a = register("51H-444.44", VehicleType.CAR, id);
        service.toggleMonthlyPassActive(a, false, "admin");
        register("51H-555.55", VehicleType.CAR, id);
        assertThrows(IllegalStateException.class, () -> service.toggleMonthlyPassActive(a, true, "admin"));
        assertFalse(passes.findAll(a.getPlate()).get(0).isActive());
        assertEquals(SpotStatus.RESERVED, spots.findById(id).getStatus());
    }

    @Test
    void renewingConflictingPassDoesNotChargeOrExtendIt() throws Exception {
        int id = spotId("O01");
        var a = register("51H-666.66", VehicleType.CAR, id);
        service.toggleMonthlyPassActive(a, false, "admin");
        register("51H-777.77", VehicleType.CAR, id);
        assertThrows(IllegalStateException.class, () -> service.renewMonthlyPass(a, 1, "admin"));
        var unchanged = passes.findAll(a.getPlate()).get(0);
        assertFalse(unchanged.isActive());
        assertEquals(a.getEndDate(), unchanged.getEndDate());
        assertEquals(a.getFeePaid(), unchanged.getFeePaid());
    }

    @Test
    void registeringOnReservedSpotFailsWithoutCreatingPass() throws Exception {
        int id = spotId("O01");
        register("51H-111.11", VehicleType.CAR, id);
        assertThrows(IllegalStateException.class, () -> register("51H-222.22", VehicleType.CAR, id));
        assertEquals(1, passes.findAll(null).size());
    }

    @Test
    void simultaneousRegistrationsCannotSellSameSpotTwice() throws Exception {
        int id = spotId("O01");
        var start = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<Boolean>> results = new ArrayList<>();
            for (String plate : List.of("51H-111.11", "51H-222.22")) {
                results.add(pool.submit(() -> {
                    start.await();
                    try { register(plate, VehicleType.CAR, id); return true; }
                    catch (IllegalStateException | SQLException expected) { return false; }
                }));
            }
            start.countDown();
            int successful = 0;
            for (var result : results) if (result.get(10, TimeUnit.SECONDS)) successful++;
            assertEquals(1, successful);
            assertEquals(1, passes.findAll(null).size());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void expiredReservationIsReleasedBeforeGuestCheckIn() throws Exception {
        int id = spotId("O01");
        register("51H-111.11", VehicleType.CAR, id);
        sql("UPDATE monthly_passes SET start_date=DATE '" + LocalDate.now().minusMonths(2)
                + "', end_date=DATE '" + LocalDate.now().minusDays(1) + "'");
        var guest = service.checkIn("51H-222.22", VehicleType.CAR, null, "admin", "");
        assertEquals(id, guest.session().getSpotId());
        assertFalse(guest.session().isMonthlyPass());
    }

    @Test
    void expiredReservationIsReleasedOnRefreshButMaintenanceAndOccupiedSpotsArePreserved() throws Exception {
        int expired = spotId("O01"), maintenance = spotId("O02"), occupied = spotId("O03");
        register("51H-111.11", VehicleType.CAR, expired);
        register("51H-222.22", VehicleType.CAR, maintenance);
        register("51H-333.33", VehicleType.CAR, occupied);
        service.changeSpotStatus(maintenance, "O02", SpotStatus.MAINTENANCE, "admin");
        service.checkIn("51H-333.33", VehicleType.CAR, occupied, "admin", "");
        sql("UPDATE monthly_passes SET start_date=DATE '" + LocalDate.now().minusMonths(2)
                + "', end_date=DATE '" + LocalDate.now().minusDays(1) + "'");
        var stats = service.getDashboardStats();
        service.getAllSpots();
        assertEquals(0, stats.getActiveMonthlyPasses());
        assertEquals(SpotStatus.AVAILABLE, spots.findById(expired).getStatus());
        assertEquals(SpotStatus.MAINTENANCE, spots.findById(maintenance).getStatus());
        assertTrue(spots.findById(occupied).isOccupied());
    }

    @Test
    void futurePassDoesNotReserveTodayButBlocksOverlappingPass() throws Exception {
        int id = spotId("O01");
        service.registerMonthlyPass("51H-111.11", VehicleType.CAR, "A", "", LocalDate.now().plusDays(10), 1, id, "admin");
        assertEquals(SpotStatus.AVAILABLE, spots.findById(id).getStatus());
        assertThrows(IllegalStateException.class, () -> register("51H-222.22", VehicleType.CAR, id));
    }

    @Test
    void todayReportAgreesWithDashboardForOvernightCheckout() throws Exception {
        var in = service.checkIn("59A1-777.77", VehicleType.MOTORBIKE, null, "admin", "");
        sql("UPDATE sessions SET checkin=TIMESTAMP '" + LocalDate.now().minusDays(1)
                + " 23:59:00' WHERE id=" + in.session().getId());
        service.checkOut(in.session().getId(), "Tiền mặt", "admin");
        var today = service.searchHistory(LocalDate.now(), LocalDate.now(), null, "COMPLETED", null);
        assertEquals(1, today.size());
        assertEquals(service.getDashboardStats().getTodayRevenue(), today.stream().mapToLong(ParkingSession::getFee).sum());
        assertTrue(service.searchHistory(LocalDate.now().minusDays(1), LocalDate.now().minusDays(1), null, "COMPLETED", null).isEmpty());
    }

    @Test
    void activeHistoryStillUsesEntryDate() throws Exception {
        service.checkIn("59A1-888.88", VehicleType.MOTORBIKE, null, "admin", "");
        assertEquals(1, service.searchHistory(LocalDate.now(), LocalDate.now(), null, "PARKED", null).size());
    }

    @Test
    void refreshPreservesManualSpotAndFallsBackIfItBecomesOccupied() throws Exception {
        var all = service.getAllSpots();
        SwingUtilities.invokeAndWait(() -> {
            try {
                var logs = new AuditLogDao(factory);
                var auth = new AuthService(new UserDao(factory), logs);
                var panel = new SmartGatePanel(service, auth, () -> {});
                panel.refreshData(all, List.of());
                Field field = SmartGatePanel.class.getDeclaredField("spotInCombo");
                field.setAccessible(true);
                JComboBox<?> combo = (JComboBox<?>) field.get(panel);
                combo.setSelectedIndex(2);
                String selected = combo.getSelectedItem().toString();
                var reordered = new ArrayList<>(all);
                Collections.reverse(reordered);
                panel.refreshData(reordered, List.of());
                assertEquals(selected, combo.getSelectedItem().toString());
                var target = all.stream().filter(s -> selected.startsWith(s.getCode() + " ")).findFirst().orElseThrow();
                target.setOccupied(true);
                panel.refreshData(all, List.of());
                assertEquals(0, combo.getSelectedIndex());
            } catch (ReflectiveOperationException ex) {
                throw new RuntimeException(ex);
            }
        });
    }

    @Test
    void febFirstOneMonthPlusOneMonthRenewalMatchesTwoMonths() throws Exception {
        LocalDate feb1 = LocalDate.of(2026, 2, 1);
        service.registerMonthlyPass("51H-700.01", VehicleType.CAR, "A", "", feb1, 1, null, "admin");
        MonthlyPass pass = passes.findAll("51H70001").get(0);
        assertEquals(LocalDate.of(2026, 2, 28), pass.getEndDate());

        // Bất kể ngày hiện tại là ngày nào nếu vé chưa hết hạn tại thời điểm gia hạn, test bằng clock ở 2026-02-15
        java.time.Clock febClock = java.time.Clock.fixed(
                LocalDateTime.of(2026, 2, 15, 10, 0).atZone(java.time.ZoneId.systemDefault()).toInstant(),
                java.time.ZoneId.systemDefault());
        var febService = new ParkingService(factory, spots, new SessionDao(factory), new PricingDao(factory),
                passes, new AuditLogDao(factory), new PricingService(), febClock);
        febService.renewMonthlyPass(pass, 1, "admin");
        MonthlyPass renewed = passes.findAll("51H70001").get(0);
        assertEquals(LocalDate.of(2026, 3, 31), renewed.getEndDate());
    }

    @Test
    void lockedOrExpiredMonthlyPassIsChargedOnCheckoutEvenIfValidAtCheckin() throws Exception {
        MonthlyPass pass = register("51H-700.02", VehicleType.CAR, null);
        var in = service.checkIn("51H-700.02", VehicleType.CAR, null, "admin", "").session();
        assertTrue(in.isMonthlyPass());

        // Trường hợp 1: Vé bị khóa sau khi xe đã vào bãi -> lúc ra phải thu phí vé lượt
        service.toggleMonthlyPassActive(pass, false, "admin");
        assertFalse(service.previewFee(in, LocalDateTime.now()).monthlyPassApplied());
        var outLocked = service.checkOut(in.getId(), "Tiền mặt", "admin").session();
        assertEquals(20_000, outLocked.getFee());
        assertFalse(outLocked.isMonthlyPass());

        // Trường hợp 2: Vé hết hạn sau khi xe đã vào bãi -> lúc ra phải thu phí vé lượt
        MonthlyPass pass2 = register("51H-700.03", VehicleType.MOTORBIKE, null);
        var in2 = service.checkIn("51H-700.03", VehicleType.MOTORBIKE, null, "admin", "").session();
        sql("UPDATE monthly_passes SET start_date = DATE '2020-01-01', end_date = DATE '2020-01-31' WHERE id = " + pass2.getId());
        var outExpired = service.checkOut(in2.getId(), "Tiền mặt", "admin").session();
        assertEquals(5_000, outExpired.getFee());
        assertFalse(outExpired.isMonthlyPass());
    }

    @Test
    void findAllWithOccupancyIncludesMonthlyPassDetailsForReservedSpots() throws Exception {
        ParkingSpot targetSpot = spots.findAllWithOccupancy().stream()
                .filter(s -> s.getVehicleType() == VehicleType.CAR && s.getStatus() == SpotStatus.AVAILABLE)
                .findFirst().orElseThrow();
        service.registerMonthlyPass("51H-889.99", VehicleType.CAR, "Trần Minh Anh", "0909123456",
                LocalDate.now(), 1, targetSpot.getId(), "admin");

        ParkingSpot updated = spots.findAllWithOccupancy().stream()
                .filter(s -> s.getId() == targetSpot.getId())
                .findFirst().orElseThrow();
        assertEquals(SpotStatus.RESERVED, updated.getStatus());
        assertEquals("51H-889.99", updated.getReservedPlate());
        assertEquals("Trần Minh Anh", updated.getReservedOwnerName());
        assertEquals("0909123456", updated.getReservedPhone());
        assertNotNull(updated.getReservedEndDate());
    }
}
