package vn.edu.parking;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import vn.edu.parking.config.*;
import vn.edu.parking.dao.*;
import vn.edu.parking.model.*;
import vn.edu.parking.service.*;
import vn.edu.parking.ui.SmartGatePanel;
import vn.edu.parking.ui.AdminSettingsPanel;
import vn.edu.parking.ui.MonthlyPassPanel;
import vn.edu.parking.util.*;

import javax.swing.*;
import java.nio.file.*;
import java.sql.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

class AdditionalRegressionTest {
    private DatabaseConfig config;
    private ConnectionFactory factory;
    private SpotDao spots;
    private MonthlyPassDao passes;
    private ParkingService service;
    private MutableClock clock;

    static class MutableClock extends Clock {
        Instant instant;
        MutableClock() { instant = LocalDate.now().atTime(12, 0).atZone(getZone()).toInstant(); }
        void advance(long seconds) { instant = instant.plusSeconds(seconds); }
        public ZoneId getZone() { return ZoneId.systemDefault(); }
        public Clock withZone(ZoneId zone) { return Clock.fixed(instant, zone); }
        public Instant instant() { return instant; }
    }

    @BeforeEach void setup() throws Exception {
        config = new DatabaseConfig("jdbc:h2:mem:extra_" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000", "sa", "");
        factory = new ConnectionFactory(config);
        new DatabaseInitializer(factory).initialize();
        spots = new SpotDao(factory);
        passes = new MonthlyPassDao(factory);
        clock = new MutableClock();
        service = serviceFor(factory);
    }

    private ParkingService serviceFor(ConnectionFactory f) {
        return new ParkingService(f, new SpotDao(f), new SessionDao(f), new PricingDao(f),
                new MonthlyPassDao(f), new AuditLogDao(f), new PricingService(), clock);
    }
    @AfterEach void shutdown() throws Exception {
        try (var c = factory.getConnection(); var s = c.createStatement()) { s.execute("SHUTDOWN"); }
    }
    private void sql(String sql) throws Exception {
        try (var c = factory.getConnection(); var s = c.createStatement()) { s.execute(sql); }
    }
    private int id(String code) throws Exception {
        return spots.findAllWithOccupancy().stream().filter(s -> code.equals(s.getCode())).findFirst().orElseThrow().getId();
    }
    private MonthlyPass register(String plate, Integer spot) throws Exception {
        service.registerMonthlyPass(plate, VehicleType.CAR, "Khách", "", LocalDate.now(), 1, spot, "admin");
        return passes.findAll(plate).get(0);
    }
    private AuthService auth(String name, String password) throws Exception {
        var auth = new AuthService(new UserDao(factory), new AuditLogDao(factory));
        auth.login(name, password);
        return auth;
    }
    private void assertStillParked(ParkingSession session) throws Exception {
        assertNotNull(service.findActiveByPlateOrTicket(session.getPlate()));
        assertTrue(spots.findById(session.getSpotId()).isOccupied());
        assertEquals(0, service.getDashboardStats().getTodayRevenue());
    }

    @Test void cannotChangeTypeOfReservedMonthlySpotButCanEditZone() throws Exception {
        int spot = id("O01");
        register("51H-123.45", spot);
        assertThrows(IllegalStateException.class, () -> service.updateSpotDetails(spot, "O01", "Khu mới", VehicleType.MOTORBIKE, "admin"));
        service.updateSpotDetails(spot, "O01", "Khu mới", VehicleType.CAR, "admin");
        assertEquals(VehicleType.CAR, spots.findById(spot).getVehicleType());
        assertEquals("Khu mới", spots.findById(spot).getZone());
        assertEquals(spot, service.checkIn("51H12345", VehicleType.CAR, null, "admin", "").session().getSpotId());
    }
    @Test void futureAssignedPassAlsoProtectsVehicleType() throws Exception {
        int spot = id("O01");
        service.registerMonthlyPass("51H12345", VehicleType.CAR, "A", "", LocalDate.now().plusMonths(1), 1, spot, "admin");
        assertThrows(IllegalStateException.class, () -> spots.updateSpotDetails(spot, "A", VehicleType.MOTORBIKE));
    }
    @Test void expiredPassDoesNotPreventDeletingUnusedSpot() throws Exception {
        int spot = id("O01");
        var pass = register("51H12345", spot);
        sql("UPDATE monthly_passes SET start_date=DATE '2020-01-01', end_date=DATE '2020-01-31'");
        spots.deleteSpot(spot);
        assertNull(spots.findById(spot));
        assertNull(passes.findAll(pass.getPlate()).get(0).getAssignedSpotId());
    }

    @FunctionalInterface interface Operation { void run(int task) throws Exception; }
    private int concurrent(int count, Operation operation) throws Exception {
        var start = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(count);
        try {
            List<Future<Boolean>> results = new ArrayList<>();
            for (int i=0; i<count; i++) {
                int task=i;
                results.add(pool.submit(() -> {
                    start.await();
                    try { operation.run(task); return true; }
                    catch (IllegalArgumentException | IllegalStateException expected) { return false; }
                }));
            }
            start.countDown();
            int successes=0;
            for (var result : results) if (result.get(20, TimeUnit.SECONDS)) successes++;
            return successes;
        } finally { pool.shutdownNow(); }
    }
    @Test void concurrentSamePlateAtDifferentSpotsAcrossFactoriesOnlyEntersOnce() throws Exception {
        var second = serviceFor(new ConnectionFactory(config));
        var ids = spots.findAllWithOccupancy().stream().filter(s -> s.getVehicleType()==VehicleType.CAR).limit(8).map(ParkingSpot::getId).toList();
        assertEquals(1, concurrent(ids.size(), i -> (i%2==0 ? service : second).checkIn(
                i%2==0 ? "51H-123.45" : "51h 12345", VehicleType.CAR, ids.get(i), "admin", "")));
        assertEquals(1, service.getActiveSessions(null, null).size());
        assertEquals(1, service.getAllSpots().stream().filter(ParkingSpot::isOccupied).count());
    }
    @Test void concurrentUnassignedPassesCannotOverlapForSamePlate() throws Exception {
        var second = serviceFor(new ConnectionFactory(config));
        assertEquals(1, concurrent(6, i -> (i%2==0 ? service : second).registerMonthlyPass(
                i%2==0 ? "51H-123.45" : "51h 12345", VehicleType.CAR, "A", "", LocalDate.now(), 1, null, "admin")));
        assertEquals(1, passes.findAll(null).size());
    }
    @Test void concurrentRenewalsDoNotLoseMonthsOrFees() throws Exception {
        var pass=register("51H12345", null);
        var second=serviceFor(new ConnectionFactory(config));
        assertEquals(4, concurrent(4, i -> (i%2==0 ? service : second).renewMonthlyPass(pass, 1, "admin")));
        var updated=passes.findAll(null).get(0);
        assertEquals(pass.getEndDate().plusMonths(4), updated.getEndDate());
        assertEquals(pass.getFeePaid()*5, updated.getFeePaid());
    }
    @Test void concurrentCheckoutsChargeOnlyOnce() throws Exception {
        var in=service.checkIn("51H12345", VehicleType.CAR, null, "admin", "").session();
        assertEquals(1, concurrent(6, i -> serviceFor(new ConnectionFactory(config)).checkOut(in.getId(), "Tiền mặt", "admin")));
        assertEquals(1, service.searchHistory(null,null,null,"COMPLETED",null).size());
    }
    @Test void databaseRejectsDuplicateTicketAndInitializerIsRepeatable() throws Exception {
        var a=service.checkIn("51H12345", VehicleType.CAR, null, "admin", "").session();
        var b=service.checkIn("51H54321", VehicleType.CAR, null, "admin", "").session();
        assertNotEquals(a.getTicketCode(),b.getTicketCode());
        assertTrue(a.getTicketCode().length()<=30);
        assertThrows(SQLException.class, () -> sql("UPDATE sessions SET ticket_code='" + a.getTicketCode()+"' WHERE id="+b.getId()));
        new DatabaseInitializer(factory).initialize();
        assertEquals(b.getId(),service.findActiveByPlateOrTicket(b.getTicketCode()).getId());
    }
    @Test void legacyDuplicateTicketsStopUpgradeWithoutRewritingPrintedCodes() throws Exception {
        var a=service.checkIn("51H12345", VehicleType.CAR, null, "admin", "").session();
        service.checkIn("51H54321", VehicleType.CAR, null, "admin", "");
        sql("DROP INDEX ux_sessions_ticket_unique");
        sql("UPDATE sessions SET ticket_code='"+a.getTicketCode()+"'");
        assertThrows(SQLException.class, () -> new DatabaseInitializer(factory).initialize());
        assertTrue(service.getActiveSessions(null,null).stream().allMatch(s->a.getTicketCode().equals(s.getTicketCode())));
    }
    @Test void priceBoundaryRequiresNewConfirmationAndRollsBackOldQuote() throws Exception {
        var in=service.checkIn("51H12345",VehicleType.CAR,null,"admin","").session();
        clock.advance(3599);
        long old=service.previewFee(in,LocalDateTime.now(clock)).finalFee();
        clock.advance(2);
        var changed=assertThrows(FeeChangedException.class,()->service.checkOut(in.getId(),"Tiền mặt","admin",old));
        assertTrue(changed.getBreakdown().finalFee()>old);
        assertStillParked(in);
        var out=service.checkOut(in.getId(),"Tiền mặt","admin",changed.getBreakdown().finalFee());
        assertEquals(changed.getBreakdown().finalFee(),out.session().getFee());
        assertFalse(spots.findById(in.getSpotId()).isOccupied());
    }
    @Test void changedPricingRequiresNewConfirmation() throws Exception {
        var in=service.checkIn("51H12345",VehicleType.CAR,null,"admin","").session();
        long quoted=service.previewFee(in,LocalDateTime.now(clock)).finalFee();
        var rule=service.getPricingRules().get(VehicleType.CAR);
        rule.setHourlyRate(rule.getHourlyRate()+1000);
        service.savePricingRule(rule,"admin");
        assertThrows(FeeChangedException.class,()->service.checkOut(in.getId(),"Tiền mặt","admin",quoted));
        assertStillParked(in);
    }
    @Test void invalidPaymentDoesNotCompleteSession() throws Exception {
        var in=service.checkIn("51H12345",VehicleType.CAR,null,"admin","").session();
        assertThrows(IllegalArgumentException.class,()->service.checkOut(in.getId(),"Sai phương thức","admin"));
        assertStillParked(in);
    }
    private static Object field(Object target,String name) throws Exception {
        var f=target.getClass().getDeclaredField(name); f.setAccessible(true); return f.get(target);
    }
    @Test void swingRefreshUpdatesLookedUpQuoteAndClearsFinishedSession() throws Exception {
        clock.instant=Instant.now().minusSeconds(60).truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
        var in=service.checkIn("51H12345",VehicleType.CAR,null,"admin","").session();
        SwingUtilities.invokeAndWait(()->{
            try {
                var panel=new SmartGatePanel(service,new AuthService(new UserDao(factory),new AuditLogDao(factory)),()->{});
                panel.refreshData(service.getAllSpots(),service.getActiveSessions(null,null));
                panel.loadSessionForCheckOut(in.getPlate());
                long previous=((FeeBreakdown)field(panel,"currentBreakdown")).finalFee();
                var rule=service.getPricingRules().get(VehicleType.CAR);
                rule.setHourlyRate(rule.getHourlyRate()+1000);
                service.savePricingRule(rule,"admin");
                panel.refreshData(service.getAllSpots(),service.getActiveSessions(null,null));
                assertEquals(previous+1000,((FeeBreakdown)field(panel,"currentBreakdown")).finalFee());
                service.checkOut(in.getId(),"Tiền mặt","admin");
                panel.refreshData(service.getAllSpots(),service.getActiveSessions(null,null));
                assertNull(field(panel,"selectedOutSession"));
                assertNull(field(panel,"currentBreakdown"));
                assertFalse(((JButton)field(panel,"checkoutBtn")).isEnabled());
            } catch(Exception e) { throw new RuntimeException(e); }
        });
    }
    @Test void selectingPlaceholderClearsPreviousCheckout() throws Exception {
        clock.instant=Instant.now().minusSeconds(60).truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
        service.checkIn("51H12345",VehicleType.CAR,null,"admin","");
        SwingUtilities.invokeAndWait(()->{
            try {
                var panel=new SmartGatePanel(service,new AuthService(new UserDao(factory),new AuditLogDao(factory)),()->{});
                panel.refreshData(service.getAllSpots(),service.getActiveSessions(null,null));
                var combo=(JComboBox<?>)field(panel,"parkedQuickCombo");
                combo.setSelectedIndex(1);
                assertNotNull(field(panel,"selectedOutSession"));
                combo.setSelectedIndex(0);
                assertNull(field(panel,"selectedOutSession"));
                assertFalse(((JButton)field(panel,"checkoutBtn")).isEnabled());
            } catch(Exception e) { throw new RuntimeException(e); }
        });
    }
    @Test void impossibleDatesAreRejectedInsteadOfAdjusted() {
        for(String date:List.of("31/02/2026","29/02/2025","31/04/2026","2026-02-31"))
            assertThrows(java.time.format.DateTimeParseException.class,()->FormatUtil.parseDate(date),date);
        assertEquals(LocalDate.of(2024,2,29),FormatUtil.parseDate("29/02/2024"));
        assertEquals(LocalDate.of(2026,11,28),FormatUtil.parseDate("2026-11-28"));
    }
    @Test void platesMustHaveLettersAndDigits() throws Exception {
        for(String plate:List.of("----","....","123456","ABCD","   ","A-..")) {
            assertFalse(FormatUtil.isValidPlate(plate));
            assertThrows(IllegalArgumentException.class,()->service.checkIn(plate,VehicleType.CAR,null,"admin",""));
            assertThrows(IllegalArgumentException.class,()->register(plate,null));
        }
        assertFalse(FormatUtil.isValidPlate(null));
        assertTrue(FormatUtil.isValidPlate("51h-123.45"));
        assertEquals(0,service.getActiveSessions(null,null).size());
    }
    @Test void financialOverflowNeverRecordsNegativeCharge() throws Exception {
        var in=service.checkIn("51H12345",VehicleType.CAR,null,"admin","").session();
        var rule=service.getPricingRules().get(VehicleType.CAR);
        rule.setHourlyRate(Long.MAX_VALUE); rule.setDailyCap(0); rule.setOvernightSurcharge(0);
        service.savePricingRule(rule,"admin"); clock.advance(7200);
        assertThrows(IllegalArgumentException.class,()->service.checkOut(in.getId(),"Tiền mặt","admin"));
        assertStillParked(in);
    }
    @Test void monthlyOverflowDoesNotCreatePass() throws Exception {
        var rule=service.getPricingRules().get(VehicleType.CAR); rule.setMonthlyPrice(Long.MAX_VALUE);
        service.savePricingRule(rule,"admin");
        assertThrows(IllegalArgumentException.class,()->service.registerMonthlyPass("51H12345",VehicleType.CAR,"A","",LocalDate.now(),2,null,"admin"));
        assertTrue(passes.findAll(null).isEmpty());
    }
    @Test void staffCannotUseAdminAccountOperationsDirectly() throws Exception {
        var staff=auth("nhanvien","123456");
        assertThrows(IllegalStateException.class,staff::listUsers);
        assertThrows(IllegalStateException.class,()->staff.createUser("unauthorized","123456","A",UserRole.ADMIN));
        assertThrows(IllegalStateException.class,()->staff.resetPassword(1,"admin","123456"));
        assertThrows(IllegalStateException.class,()->staff.updateRoleAndStatus(1,"admin",UserRole.STAFF,true));
    }
    @Test void lastActiveAdminCannotBeDemoted() throws Exception {
        var admin=auth("admin","admin123");
        assertThrows(IllegalStateException.class,()->admin.updateRoleAndStatus(admin.getCurrentUser().getId(),"admin",UserRole.STAFF,true));
        assertTrue(admin.isAdmin());
    }
    @Test void demotedAdminImmediatelyLosesAccountPrivileges() throws Exception {
        var admin=auth("admin","admin123");
        admin.createUser("secondadmin","123456","Admin 2",UserRole.ADMIN);
        admin.updateRoleAndStatus(admin.getCurrentUser().getId(),"admin",UserRole.STAFF,true);
        assertFalse(admin.isAdmin());
        assertThrows(IllegalStateException.class,admin::listUsers);
    }
    @Test void externallyLockedAdminLosesPrivileges() throws Exception {
        var admin=auth("admin","admin123");
        sql("UPDATE users SET active=FALSE WHERE username='admin'");
        assertThrows(IllegalStateException.class,admin::listUsers);
    }
    @Test void oldCachedPasswordCannotUndoExternalReset() throws Exception {
        var staff=auth("nhanvien","123456");
        auth("admin","admin123").resetPassword(staff.getCurrentUser().getId(),"nhanvien","reset123");
        assertThrows(IllegalArgumentException.class,()->staff.changeOwnPassword("123456","new123"));
        staff.changeOwnPassword("reset123","new123");
        assertNotNull(auth("nhanvien","new123").getCurrentUser());
    }
    @Test void csvTreatsFormulaLikeUserTextAsText(@TempDir Path directory) throws Exception {
        var session=new ParkingSession(); session.setZone("  =1+1"); session.setPlate("51H12345");
        var file=directory.resolve("report.csv");
        CsvExportUtil.exportSessions(List.of(session),file.toFile());
        assertTrue(Files.readString(file).contains("\"'  =1+1\""));
    }
    @Test void invalidBatchPricingDoesNotPartiallySaveFirstVehicleType() throws Exception {
        var car=service.getPricingRules().get(VehicleType.CAR);
        long original=car.getHourlyRate(); car.setHourlyRate(original+1000);
        var bike=service.getPricingRules().get(VehicleType.MOTORBIKE); bike.setMonthlyPrice(-1);
        assertThrows(IllegalArgumentException.class,()->service.savePricingRules(List.of(car,bike),"admin"));
        assertEquals(original,service.getPricingRules().get(VehicleType.CAR).getHourlyRate());
        bike.setMonthlyPrice(123456);
        service.savePricingRules(List.of(car,bike),"admin");
        assertEquals(original+1000,service.getPricingRules().get(VehicleType.CAR).getHourlyRate());
        assertEquals(123456,service.getPricingRules().get(VehicleType.MOTORBIKE).getMonthlyPrice());
    }
    @Test void periodicAdminRefreshPreservesUnsavedPriceFields() throws Exception {
        var admin=auth("admin","admin123");
        SwingUtilities.invokeAndWait(()->{
            try {
                var panel=new AdminSettingsPanel(service,admin,new AuditLogDao(factory),()->{});
                panel.reloadAll();
                @SuppressWarnings("unchecked")
                var fields=(Map<VehicleType,JTextField[]>)field(panel,"pricingFields");
                fields.get(VehicleType.CAR)[0].setText("123456");
                panel.refreshAccounts();
                assertEquals("123456",fields.get(VehicleType.CAR)[0].getText());
            } catch(Exception e) { throw new RuntimeException(e); }
        });
    }
    @Test void futureMonthlyPassDisplaysNotYetValid() throws Exception {
        service.registerMonthlyPass("51H12345",VehicleType.CAR,"A","",LocalDate.now().plusDays(10),1,null,"admin");
        SwingUtilities.invokeAndWait(()->{
            try {
                var panel=new MonthlyPassPanel(passes,service,new AuthService(new UserDao(factory),new AuditLogDao(factory)),()->{});
                panel.reloadPasses();
                var table=(JTable)field(panel,"table");
                assertEquals("Chưa hiệu lực",table.getValueAt(0,9));
            } catch(Exception e) { throw new RuntimeException(e); }
        });
    }
    @Test void oversizedTextIsRejectedBeforeDatabaseWrite() throws Exception {
        assertThrows(IllegalArgumentException.class,()->service.checkIn("51H12345",VehicleType.CAR,null,"admin","x".repeat(256)));
        assertThrows(IllegalArgumentException.class,()->service.registerMonthlyPass("51H12345",VehicleType.CAR,"x".repeat(101),"",LocalDate.now(),1,null,"admin"));
        assertThrows(IllegalArgumentException.class,()->service.registerMonthlyPass("51H12345",VehicleType.CAR,"A","1".repeat(21),LocalDate.now(),1,null,"admin"));
        assertThrows(IllegalArgumentException.class,()->service.createSpot("NEW","x".repeat(41),VehicleType.CAR,"admin"));
        assertEquals(0,service.getActiveSessions(null,null).size());
        assertTrue(passes.findAll(null).isEmpty());
    }
    @Test void accumulatedRenewalOverflowRollsBackDateAndMoney() throws Exception {
        var pass=register("51H12345",null);
        sql("UPDATE monthly_passes SET fee_paid="+Long.MAX_VALUE);
        assertThrows(IllegalArgumentException.class,()->service.renewMonthlyPass(pass,1,"admin"));
        var after=passes.findAll(null).get(0);
        assertEquals(pass.getEndDate(),after.getEndDate());
        assertEquals(Long.MAX_VALUE,after.getFeePaid());
    }
    @Test void concurrentDemotionsAlwaysLeaveOneActiveAdmin() throws Exception {
        var admin=auth("admin","admin123");
        admin.createUser("otheradmin","123456","Admin2",UserRole.ADMIN);
        var admins=new UserDao(factory).findAll().stream().filter(u->u.getRole()==UserRole.ADMIN).toList();
        assertEquals(1,concurrent(2,i->new UserDao(new ConnectionFactory(config)).updateRoleAndStatus(admins.get(i).getId(),UserRole.STAFF,true)));
        assertEquals(1,new UserDao(factory).findAll().stream().filter(u->u.isActive()&&u.getRole()==UserRole.ADMIN).count());
    }
}
