package vn.edu.parking;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import vn.edu.parking.config.ConnectionFactory;
import vn.edu.parking.config.DatabaseConfig;
import vn.edu.parking.config.DatabaseInitializer;
import vn.edu.parking.config.DemoDataSeeder;
import vn.edu.parking.dao.AuditLogDao;
import vn.edu.parking.dao.MonthlyPassDao;
import vn.edu.parking.dao.PricingDao;
import vn.edu.parking.dao.SessionDao;
import vn.edu.parking.dao.SpotDao;
import vn.edu.parking.dao.UserDao;
import vn.edu.parking.model.DashboardStats;
import vn.edu.parking.model.MonthlyPass;
import vn.edu.parking.model.ParkingSession;
import vn.edu.parking.model.ParkingSpot;
import vn.edu.parking.model.SpotStatus;
import vn.edu.parking.model.UserAccount;
import vn.edu.parking.model.UserRole;
import vn.edu.parking.model.VehicleType;
import vn.edu.parking.service.AuthService;
import vn.edu.parking.service.ParkingService;
import vn.edu.parking.service.PricingService;
import vn.edu.parking.util.CsvExportUtil;
import vn.edu.parking.util.FormatUtil;
import vn.edu.parking.util.QrCodeUtil;

import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ParkingServiceIntegrationTest {
    private ConnectionFactory factory;
    private SpotDao spotDao;
    private SessionDao sessionDao;
    private PricingDao pricingDao;
    private MonthlyPassDao monthlyPassDao;
    private UserDao userDao;
    private AuditLogDao auditLogDao;
    private AuthService authService;
    private ParkingService parkingService;

    @BeforeEach
    void setUp() throws Exception {
        String dbName = "test_parking_" + UUID.randomUUID().toString().replace("-", "");
        DatabaseConfig cfg = new DatabaseConfig(
                "jdbc:h2:mem:" + dbName + ";DB_CLOSE_DELAY=-1",
                "sa",
                ""
        );
        factory = new ConnectionFactory(cfg);
        new DatabaseInitializer(factory).initialize();

        spotDao = new SpotDao(factory);
        sessionDao = new SessionDao(factory);
        pricingDao = new PricingDao(factory);
        monthlyPassDao = new MonthlyPassDao(factory);
        userDao = new UserDao(factory);
        auditLogDao = new AuditLogDao(factory);

        authService = new AuthService(userDao, auditLogDao);
        parkingService = new ParkingService(
                factory, spotDao, sessionDao, pricingDao, monthlyPassDao, auditLogDao, new PricingService()
        );
    }

    @Test
    void seedsInitialSpotsPricingAndUsersAndAuthenticates() throws Exception {
        List<ParkingSpot> spots = parkingService.getAllSpots();
        assertEquals(25, spots.size()); // 15 Xe máy + 6 Ô tô + 4 Xe điện

        UserAccount admin = authService.login("admin", "admin123");
        assertEquals(UserRole.ADMIN, admin.getRole());

        assertThrows(IllegalArgumentException.class, () -> authService.login("admin", "wrong"));
    }

    @Test
    void checkInAndCheckOutFlowUpdatesSpotAndRevenue() throws Exception {
        authService.login("nhanvien", "123456");

        ParkingService.CheckInResult inRes = parkingService.checkIn(
                "59A1-123.45", VehicleType.MOTORBIKE, null, "nhanvien", "Khách vãng lai"
        );
        ParkingSession s = inRes.session();
        assertNotNull(s.getTicketCode());
        assertEquals("M01", s.getSpotCode());
        assertEquals("59A112345", s.getPlate());

        // Chống gửi trùng 1 biển số đang ở trong bãi (kể cả khi nhập khác dấu - hoặc .)
        assertThrows(IllegalArgumentException.class, () ->
                parkingService.checkIn("59A112345", VehicleType.MOTORBIKE, null, "nhanvien", ""));

        DashboardStats midStats = parkingService.getDashboardStats();
        assertEquals(1, midStats.getParkedCount());
        assertEquals(1, midStats.getOccupiedSpots());

        ParkingService.CheckOutResult outRes = parkingService.checkOut(s.getId(), "Chuyển khoản QR", "nhanvien");
        assertEquals(5_000, outRes.session().getFee());
        assertEquals("COMPLETED", outRes.session().getStatus());
        assertEquals("Chuyển khoản QR", outRes.session().getPaymentMethod());

        DashboardStats afterStats = parkingService.getDashboardStats();
        assertEquals(0, afterStats.getParkedCount());
        assertEquals(5_000, afterStats.getTodayRevenue());
    }

    @Test
    void monthlyPassReservesAssignedSpotAndWaivesFee() throws Exception {
        authService.login("admin", "admin123");

        ParkingSpot carSpot = parkingService.getAllSpots().stream()
                .filter(sp -> sp.getCode().equals("O01"))
                .findFirst().orElseThrow();

        parkingService.registerMonthlyPass(
                "51H-886.99", VehicleType.CAR, "Nguyễn Văn A", "0909123456",
                LocalDate.now(), 1, carSpot.getId(), "admin"
        );

        ParkingSpot updatedSpot = spotDao.findById(carSpot.getId());
        assertEquals(SpotStatus.RESERVED, updatedSpot.getStatus());

        // Xe vãng lai không được chọn thủ công vào ô đã đặt trước của người khác
        assertThrows(IllegalStateException.class, () ->
                parkingService.checkIn("51K-111.22", VehicleType.CAR, carSpot.getId(), "admin", ""));

        // Xe có vé tháng tự động vào đúng ô cố định và miễn phí khi ra
        ParkingService.CheckInResult passIn = parkingService.checkIn(
                "51H-886.99", VehicleType.CAR, null, "admin", ""
        );
        assertEquals("O01", passIn.session().getSpotCode());
        assertTrue(passIn.session().isMonthlyPass());

        ParkingService.CheckOutResult passOut = parkingService.checkOut(passIn.session().getId(), "Tiền mặt", "admin");
        assertEquals(0, passOut.session().getFee());
        assertEquals("Vé tháng", passOut.session().getPaymentMethod());

        // Khi xe vé tháng ra, ô O01 vẫn giữ trạng thái RESERVED cho chủ vé tháng
        assertEquals(SpotStatus.RESERVED, spotDao.findById(carSpot.getId()).getStatus());
    }

    @Test
    void generatesQrCodeAndExportsCsv(@TempDir Path tempDir) throws Exception {
        BufferedImage qr = QrCodeUtil.createQrImage("SMARTPARKING|TICKET=SP-TEST|PLATE=59A1-12345", 160);
        assertEquals(160, qr.getWidth());
        Path qrFile = tempDir.resolve("ticket.png");
        QrCodeUtil.savePng(qr, qrFile.toFile());
        assertTrue(Files.size(qrFile) > 0);

        parkingService.checkIn("59A1-999.88", VehicleType.MOTORBIKE, null, "admin", "");
        List<ParkingSession> history = parkingService.searchHistory(LocalDate.now(), LocalDate.now(), null, "ALL", null);
        assertEquals(1, history.size());

        Path csvFile = tempDir.resolve("report.csv");
        CsvExportUtil.exportSessions(history, csvFile.toFile());
        String csvText = Files.readString(csvFile);
        assertTrue(csvText.contains("59A199988"));
    }

    @Test
    void supportsQrPayloadLookupPassLockSyncPasswordChangeAndDemoSeed() throws Exception {
        authService.login("nhanvien", "123456");

        // Đổi mật khẩu cá nhân
        assertThrows(IllegalArgumentException.class, () -> authService.changeOwnPassword("sai_mk", "newpass"));
        authService.changeOwnPassword("123456", "newpass123");
        authService.logout();
        assertEquals("nhanvien", authService.login("nhanvien", "newpass123").getUsername());

        // Tra cứu xe đang gửi trực tiếp từ chuỗi QR vé xe
        ParkingService.CheckInResult in = parkingService.checkIn("59A1-777.88", VehicleType.MOTORBIKE, null, "nhanvien", "");
        String qrScanned = "SMARTPARKING|TICKET=" + in.session().getTicketCode() + "|PLATE=59A1-777.88|SPOT=M01";
        assertEquals(in.session().getTicketCode(), FormatUtil.extractLookupKey(qrScanned));
        ParkingSession found = parkingService.findActiveByPlateOrTicket(qrScanned);
        assertNotNull(found);
        assertEquals(in.session().getId(), found.getId());

        // Khóa vé tháng phải trả lại ô đặt trước về AVAILABLE, mở khóa đặt lại RESERVED
        ParkingSpot spot = parkingService.getAllSpots().stream().filter(s -> s.getCode().equals("O02")).findFirst().orElseThrow();
        parkingService.registerMonthlyPass("51H-222.33", VehicleType.CAR, "Lê Thị B", "0909888777", LocalDate.now(), 1, spot.getId(), "admin");
        assertEquals(SpotStatus.RESERVED, spotDao.findById(spot.getId()).getStatus());

        // Không cho đăng ký trùng vé tháng đang hoạt động cho cùng biển số hoặc trùng ô cố định
        assertThrows(IllegalArgumentException.class, () ->
                parkingService.registerMonthlyPass("51H-222.33", VehicleType.CAR, "Lê Thị B", "0909888777", LocalDate.now(), 1, null, "admin"));
        assertThrows(IllegalArgumentException.class, () ->
                parkingService.registerMonthlyPass("51H-333.44", VehicleType.CAR, "Trần Văn C", "0909777666", LocalDate.now(), 1, spot.getId(), "admin"));

        // Kiểm tra parseDate tiếng Việt
        assertEquals(LocalDate.of(2026, 11, 21), FormatUtil.parseDate("21/11/2026"));
        assertThrows(IllegalArgumentException.class, () -> FormatUtil.parseDate("99/99/2026"));

        MonthlyPass pass = monthlyPassDao.findAll("51H-222.33").get(0);
        parkingService.toggleMonthlyPassActive(pass, false, "admin");
        assertEquals(SpotStatus.AVAILABLE, spotDao.findById(spot.getId()).getStatus());

        parkingService.toggleMonthlyPassActive(pass, true, "admin");
        assertEquals(SpotStatus.RESERVED, spotDao.findById(spot.getId()).getStatus());

        // DemoDataSeeder không làm lỗi DB và sinh thêm dữ liệu mẫu khi DB chưa có dữ liệu demo
        parkingService.checkOut(in.session().getId(), "Tiền mặt", "nhanvien");
        parkingService.updateSpotDetails(spot.getId(), spot.getCode(), "Khu VIP - Ô tô", VehicleType.CAR, "admin");
        assertEquals("Khu VIP - Ô tô", spotDao.findById(spot.getId()).getZone());
    }

    @Test
    void demoSeederPopulatesRealisticDataOnEmptyH2() throws Exception {
        DemoDataSeeder.seed(factory);
        DashboardStats stats = parkingService.getDashboardStats();
        assertTrue(stats.getParkedCount() >= 5);
        assertTrue(stats.getActiveMonthlyPasses() >= 2);
        assertTrue(stats.getMonthRevenue() > 0);
    }

    @Test
    void enforcesPassVehicleTypeSpotExclusivityExpiredReleaseAndRevenueParity() throws Exception {
        authService.login("admin", "admin123");

        // 1. Vé tháng xe máy không được miễn phí khi nhận cùng biển số dưới loại Ô tô
        parkingService.registerMonthlyPass("59A1-555.66", VehicleType.MOTORBIKE, "Khách A", "0901", LocalDate.now(), 1, null, "admin");
        ParkingService.CheckInResult carCheckin = parkingService.checkIn("59A155566", VehicleType.CAR, null, "admin", "");
        assertFalse(carCheckin.session().isMonthlyPass());
        ParkingService.CheckOutResult carCheckout = parkingService.checkOut(carCheckin.session().getId(), "Tiền mặt", "admin");
        assertEquals(20_000, carCheckout.session().getFee());

        // 2. Khóa vé A -> gán ô cho vé B -> không cho mở khóa hoặc gia hạn kích hoạt lại A giữ cùng ô
        ParkingSpot spotO03 = parkingService.getAllSpots().stream().filter(s -> s.getCode().equals("O03")).findFirst().orElseThrow();
        parkingService.registerMonthlyPass("51H-111.11", VehicleType.CAR, "Chủ A", "0902", LocalDate.now(), 1, spotO03.getId(), "admin");
        MonthlyPass passA = monthlyPassDao.findAll("51H11111").get(0);
        parkingService.toggleMonthlyPassActive(passA, false, "admin");
        assertEquals(SpotStatus.AVAILABLE, spotDao.findById(spotO03.getId()).getStatus());

        parkingService.registerMonthlyPass("51H-222.22", VehicleType.CAR, "Chủ B", "0903", LocalDate.now(), 1, spotO03.getId(), "admin");
        assertThrows(IllegalStateException.class, () -> parkingService.toggleMonthlyPassActive(passA, true, "admin"));
        MonthlyPass lockedPassA = monthlyPassDao.findAll("51H11111").get(0);
        assertThrows(IllegalStateException.class, () -> parkingService.renewMonthlyPass(lockedPassA, 1, "admin"));

        // 3. Vé tháng hết hạn phải tự trả ô RESERVED về AVAILABLE
        ParkingSpot spotO04 = parkingService.getAllSpots().stream().filter(s -> s.getCode().equals("O04")).findFirst().orElseThrow();
        parkingService.registerMonthlyPass("51H-444.44", VehicleType.CAR, "Hết Hạn", "0904", LocalDate.now().minusMonths(2), 1, spotO04.getId(), "admin");
        assertEquals(SpotStatus.RESERVED, spotDao.findById(spotO04.getId()).getStatus());
        List<ParkingSpot> refreshedSpots = parkingService.getAllSpots();
        ParkingSpot freedO04 = refreshedSpots.stream().filter(s -> s.getCode().equals("O04")).findFirst().orElseThrow();
        assertEquals(SpotStatus.AVAILABLE, freedO04.getStatus());

        // 4. Xe vào hôm qua, ra hôm nay phải khớp doanh thu giữa Dashboard và Báo cáo Hôm nay
        try (java.sql.Connection c = factory.getConnection();
             java.sql.PreparedStatement ps = c.prepareStatement(
                     "INSERT INTO sessions(ticket_code, plate, type, spot_id, checkin, checkout, fee, status, is_monthly_pass, payment_method) VALUES('SP-YEST', '59B199999', 'Xe máy', 1, ?, ?, 35000, 'COMPLETED', FALSE, 'Tiền mặt')")) {
            ps.setTimestamp(1, java.sql.Timestamp.valueOf(java.time.LocalDateTime.now().minusDays(1)));
            ps.setTimestamp(2, java.sql.Timestamp.valueOf(java.time.LocalDateTime.now()));
            ps.executeUpdate();
        }
        DashboardStats dash = parkingService.getDashboardStats();
        List<ParkingSession> todayHistory = parkingService.searchHistory(LocalDate.now(), LocalDate.now(), null, "COMPLETED", null);
        long reportTodayRev = todayHistory.stream().mapToLong(ParkingSession::getFee).sum();
        assertEquals(dash.getTodayRevenue(), reportTodayRev);
    }
}
