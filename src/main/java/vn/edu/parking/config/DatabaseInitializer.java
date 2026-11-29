package vn.edu.parking.config;

import vn.edu.parking.model.SpotStatus;
import vn.edu.parking.model.UserRole;
import vn.edu.parking.model.VehicleType;
import vn.edu.parking.util.PasswordUtil;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDateTime;

/**
 * Khởi tạo và nâng cấp an toàn cấu trúc bảng, chỉ mục và dữ liệu mẫu cho cả SQL Server và H2.
 */
public class DatabaseInitializer {
    private final ConnectionFactory factory;

    public DatabaseInitializer(ConnectionFactory factory) {
        this.factory = factory;
    }

    public void initialize() throws SQLException {
        try (Connection c = factory.getConnection()) {
            boolean sqlServer = factory.isSqlServer();
            if (sqlServer) {
                initSqlServerSchema(c);
            } else {
                initH2Schema(c);
            }
            backfillMonthlyPassPayments(c);
            initializeWriteMutex(c);
            ensureUniqueTickets(c);
            seedSpotsIfNeeded(c);
            seedPricingIfEmpty(c);
            seedUsersIfEmpty(c);
        }
    }

    private void initializeWriteMutex(Connection c) throws SQLException {
        try (Statement s = c.createStatement()) {
            s.execute(factory.isSqlServer()
                    ? "IF OBJECT_ID('parking_mutex','U') IS NULL CREATE TABLE parking_mutex (id INT PRIMARY KEY)"
                    : "CREATE TABLE IF NOT EXISTS parking_mutex (id INT PRIMARY KEY)");
        }
        if (count(c, "SELECT COUNT(*) FROM parking_mutex WHERE id = 1") == 0) {
            try (Statement s = c.createStatement()) {
                s.executeUpdate("INSERT INTO parking_mutex(id) VALUES(1)");
            } catch (SQLException ex) {
                // Một tiến trình khởi tạo khác có thể vừa tạo cùng bản ghi.
                if (count(c, "SELECT COUNT(*) FROM parking_mutex WHERE id = 1") == 0) throw ex;
            }
        }
    }

    private void ensureUniqueTickets(Connection c) throws SQLException {
        try (Statement s = c.createStatement(); ResultSet rs = s.executeQuery(
                "SELECT ticket_code FROM sessions WHERE ticket_code IS NOT NULL GROUP BY ticket_code HAVING COUNT(*) > 1")) {
            if (rs.next()) {
                throw new SQLException("CSDL cũ có mã vé bị trùng. Hãy sao lưu và đối soát mã vé trước khi nâng cấp. Không tự đổi mã vé đang dùng.");
            }
        }
        try (Statement s = c.createStatement()) {
            if (factory.isSqlServer()) {
                s.execute("SET QUOTED_IDENTIFIER ON");
                s.execute("IF NOT EXISTS (SELECT 1 FROM sys.indexes WHERE name='ux_sessions_ticket_unique' AND object_id=OBJECT_ID('sessions')) CREATE UNIQUE INDEX ux_sessions_ticket_unique ON sessions(ticket_code) WHERE ticket_code IS NOT NULL");
            } else {
                s.execute("CREATE UNIQUE INDEX IF NOT EXISTS ux_sessions_ticket_unique ON sessions(ticket_code)");
            }
        }
    }

    private void initSqlServerSchema(Connection c) throws SQLException {
        try (Statement s = c.createStatement()) {
            s.execute("""
                    IF OBJECT_ID('spots','U') IS NULL
                    CREATE TABLE spots (
                        id INT IDENTITY(1,1) PRIMARY KEY,
                        code VARCHAR(15) NOT NULL UNIQUE,
                        zone NVARCHAR(40) NOT NULL DEFAULT N'Khu A - Xe máy',
                        type NVARCHAR(20) NOT NULL,
                        status VARCHAR(20) NOT NULL DEFAULT 'AVAILABLE',
                        occupied BIT NOT NULL DEFAULT 0
                    )
                    """);
            s.execute("""
                    IF OBJECT_ID('sessions','U') IS NULL
                    CREATE TABLE sessions (
                        id BIGINT IDENTITY(1,1) PRIMARY KEY,
                        ticket_code VARCHAR(30) NULL,
                        plate NVARCHAR(20) NOT NULL,
                        type NVARCHAR(20) NOT NULL,
                        spot_id INT NOT NULL REFERENCES spots(id),
                        checkin DATETIME2 NOT NULL,
                        checkout DATETIME2 NULL,
                        fee BIGINT NOT NULL DEFAULT 0,
                        status VARCHAR(20) NOT NULL DEFAULT 'PARKED',
                        is_monthly_pass BIT NOT NULL DEFAULT 0,
                        payment_method NVARCHAR(30) NOT NULL DEFAULT N'Tiền mặt',
                        operator_in NVARCHAR(50) NULL,
                        operator_out NVARCHAR(50) NULL,
                        note NVARCHAR(255) NULL
                    )
                    """);
            s.execute("""
                    IF OBJECT_ID('pricing_rules','U') IS NULL
                    CREATE TABLE pricing_rules (
                        vehicle_type NVARCHAR(20) PRIMARY KEY,
                        hourly_rate BIGINT NOT NULL,
                        free_minutes INT NOT NULL DEFAULT 0,
                        overnight_surcharge BIGINT NOT NULL DEFAULT 0,
                        daily_cap BIGINT NOT NULL DEFAULT 0,
                        monthly_price BIGINT NOT NULL DEFAULT 0
                    )
                    """);
            s.execute("""
                    IF OBJECT_ID('monthly_passes','U') IS NULL
                    CREATE TABLE monthly_passes (
                        id INT IDENTITY(1,1) PRIMARY KEY,
                        plate NVARCHAR(20) NOT NULL,
                        vehicle_type NVARCHAR(20) NOT NULL,
                        owner_name NVARCHAR(100) NOT NULL,
                        phone VARCHAR(20) NULL,
                        start_date DATE NOT NULL,
                        end_date DATE NOT NULL,
                        assigned_spot_id INT NULL REFERENCES spots(id),
                        fee_paid BIGINT NOT NULL DEFAULT 0,
                        active BIT NOT NULL DEFAULT 1
                    )
                    """);
            s.execute("""
                    IF OBJECT_ID('users','U') IS NULL
                    CREATE TABLE users (
                        id INT IDENTITY(1,1) PRIMARY KEY,
                        username VARCHAR(50) NOT NULL UNIQUE,
                        password_hash VARCHAR(255) NOT NULL,
                        full_name NVARCHAR(100) NOT NULL,
                        role VARCHAR(20) NOT NULL DEFAULT 'STAFF',
                        active BIT NOT NULL DEFAULT 1,
                        created_at DATETIME2 NOT NULL DEFAULT GETDATE()
                    )
                    """);
            s.execute("""
                    IF OBJECT_ID('audit_logs','U') IS NULL
                    CREATE TABLE audit_logs (
                        id BIGINT IDENTITY(1,1) PRIMARY KEY,
                        username VARCHAR(50) NOT NULL,
                        action NVARCHAR(60) NOT NULL,
                        details NVARCHAR(500) NULL,
                        created_at DATETIME2 NOT NULL DEFAULT GETDATE()
                    )
                    """);
            s.execute("IF OBJECT_ID('monthly_pass_payments','U') IS NULL CREATE TABLE monthly_pass_payments (id BIGINT IDENTITY(1,1) PRIMARY KEY, pass_id INT NOT NULL REFERENCES monthly_passes(id), amount BIGINT NOT NULL, paid_at DATETIME2 NOT NULL, payment_type VARCHAR(20) NOT NULL)");
            s.execute("IF NOT EXISTS (SELECT 1 FROM sys.indexes WHERE name='idx_monthly_pass_payments_paid_at' AND object_id=OBJECT_ID('monthly_pass_payments')) CREATE INDEX idx_monthly_pass_payments_paid_at ON monthly_pass_payments(paid_at)");
        }

        migrateLegacySqlServerColumns(c);

        try (Statement s = c.createStatement()) {
            s.execute("IF NOT EXISTS (SELECT 1 FROM sys.indexes WHERE name='idx_sessions_status' AND object_id=OBJECT_ID('sessions')) CREATE INDEX idx_sessions_status ON sessions(status)");
            s.execute("IF NOT EXISTS (SELECT 1 FROM sys.indexes WHERE name='idx_sessions_plate_status' AND object_id=OBJECT_ID('sessions')) CREATE INDEX idx_sessions_plate_status ON sessions(plate,status)");
            s.execute("IF NOT EXISTS (SELECT 1 FROM sys.indexes WHERE name='idx_sessions_checkout' AND object_id=OBJECT_ID('sessions')) CREATE INDEX idx_sessions_checkout ON sessions(checkout)");
            s.execute("IF NOT EXISTS (SELECT 1 FROM sys.indexes WHERE name='idx_sessions_ticket' AND object_id=OBJECT_ID('sessions')) CREATE INDEX idx_sessions_ticket ON sessions(ticket_code)");
            s.execute("IF NOT EXISTS (SELECT 1 FROM sys.indexes WHERE name='idx_passes_plate_active' AND object_id=OBJECT_ID('monthly_passes')) CREATE INDEX idx_passes_plate_active ON monthly_passes(plate,active)");
        }
    }

    /**
     * Nâng cấp an toàn các bảng cũ (nếu người dùng đã chạy phiên bản đầu tiên trước đó).
     * Tách riêng từng Statement để SQL Server không báo lỗi biên dịch cột mới trong cùng batch.
     */
    private void migrateLegacySqlServerColumns(Connection c) throws SQLException {
        boolean migratedZones = addColumnIfMissing(c, "spots", "zone", "NVARCHAR(40) NOT NULL DEFAULT N'Khu A - Xe máy'");
        if (migratedZones) {
            try (Statement s = c.createStatement()) {
                s.execute("UPDATE spots SET zone = CASE WHEN type = N'Ô tô' THEN N'Khu B - Ô tô' WHEN type = N'Xe điện' THEN N'Khu E - Xe điện' ELSE N'Khu A - Xe máy' END");
            }
        }

        boolean migratedStatus = addColumnIfMissing(c, "spots", "status", "VARCHAR(20) NOT NULL DEFAULT 'AVAILABLE'");
        if (migratedStatus) {
            try (Statement s = c.createStatement()) {
                s.execute("UPDATE spots SET status = CASE WHEN occupied = 1 THEN 'OCCUPIED' ELSE 'AVAILABLE' END");
            }
        }

        boolean addedTicketCode = addColumnIfMissing(c, "sessions", "ticket_code", "VARCHAR(30) NULL");
        if (addedTicketCode) {
            try (Statement s = c.createStatement()) {
                s.execute("UPDATE sessions SET ticket_code = 'SP-LEGACY-' + CAST(id AS VARCHAR(20)) WHERE ticket_code IS NULL");
            }
        }
        addColumnIfMissing(c, "sessions", "is_monthly_pass", "BIT NOT NULL DEFAULT 0");
        addColumnIfMissing(c, "sessions", "payment_method", "NVARCHAR(30) NOT NULL DEFAULT N'Tiền mặt'");
        addColumnIfMissing(c, "sessions", "operator_in", "NVARCHAR(50) NULL");
        addColumnIfMissing(c, "sessions", "operator_out", "NVARCHAR(50) NULL");
        addColumnIfMissing(c, "sessions", "note", "NVARCHAR(255) NULL");
    }

    private boolean addColumnIfMissing(Connection c, String table, String column, String definition) throws SQLException {
        String checkSql = "SELECT COL_LENGTH(?, ?)";
        try (PreparedStatement ps = c.prepareStatement(checkSql)) {
            ps.setString(1, table);
            ps.setString(2, column);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next() && rs.getObject(1) == null) {
                    try (Statement alter = c.createStatement()) {
                        alter.execute("ALTER TABLE " + table + " ADD " + column + " " + definition);
                    }
                    return true;
                }
            }
        }
        return false;
    }

    private void initH2Schema(Connection c) throws SQLException {
        try (Statement s = c.createStatement()) {
            s.execute("""
                    CREATE TABLE IF NOT EXISTS spots (
                        id INT AUTO_INCREMENT PRIMARY KEY,
                        code VARCHAR(15) NOT NULL UNIQUE,
                        zone VARCHAR(40) NOT NULL DEFAULT 'Khu A - Xe máy',
                        type VARCHAR(20) NOT NULL,
                        status VARCHAR(20) NOT NULL DEFAULT 'AVAILABLE',
                        occupied BOOLEAN NOT NULL DEFAULT FALSE
                    )
                    """);
            s.execute("""
                    CREATE TABLE IF NOT EXISTS sessions (
                        id BIGINT AUTO_INCREMENT PRIMARY KEY,
                        ticket_code VARCHAR(30) NULL,
                        plate VARCHAR(20) NOT NULL,
                        type VARCHAR(20) NOT NULL,
                        spot_id INT NOT NULL REFERENCES spots(id),
                        checkin TIMESTAMP NOT NULL,
                        checkout TIMESTAMP NULL,
                        fee BIGINT NOT NULL DEFAULT 0,
                        status VARCHAR(20) NOT NULL DEFAULT 'PARKED',
                        is_monthly_pass BOOLEAN NOT NULL DEFAULT FALSE,
                        payment_method VARCHAR(30) NOT NULL DEFAULT 'Tiền mặt',
                        operator_in VARCHAR(50) NULL,
                        operator_out VARCHAR(50) NULL,
                        note VARCHAR(255) NULL
                    )
                    """);
            s.execute("""
                    CREATE TABLE IF NOT EXISTS pricing_rules (
                        vehicle_type VARCHAR(20) PRIMARY KEY,
                        hourly_rate BIGINT NOT NULL,
                        free_minutes INT NOT NULL DEFAULT 0,
                        overnight_surcharge BIGINT NOT NULL DEFAULT 0,
                        daily_cap BIGINT NOT NULL DEFAULT 0,
                        monthly_price BIGINT NOT NULL DEFAULT 0
                    )
                    """);
            s.execute("""
                    CREATE TABLE IF NOT EXISTS monthly_passes (
                        id INT AUTO_INCREMENT PRIMARY KEY,
                        plate VARCHAR(20) NOT NULL,
                        vehicle_type VARCHAR(20) NOT NULL,
                        owner_name VARCHAR(100) NOT NULL,
                        phone VARCHAR(20) NULL,
                        start_date DATE NOT NULL,
                        end_date DATE NOT NULL,
                        assigned_spot_id INT NULL REFERENCES spots(id),
                        fee_paid BIGINT NOT NULL DEFAULT 0,
                        active BOOLEAN NOT NULL DEFAULT TRUE
                    )
                    """);
            s.execute("""
                    CREATE TABLE IF NOT EXISTS users (
                        id INT AUTO_INCREMENT PRIMARY KEY,
                        username VARCHAR(50) NOT NULL UNIQUE,
                        password_hash VARCHAR(255) NOT NULL,
                        full_name VARCHAR(100) NOT NULL,
                        role VARCHAR(20) NOT NULL DEFAULT 'STAFF',
                        active BOOLEAN NOT NULL DEFAULT TRUE,
                        created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
                    )
                    """);
            s.execute("""
                    CREATE TABLE IF NOT EXISTS audit_logs (
                        id BIGINT AUTO_INCREMENT PRIMARY KEY,
                        username VARCHAR(50) NOT NULL,
                        action VARCHAR(60) NOT NULL,
                        details VARCHAR(500) NULL,
                        created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
                    )
                    """);
            s.execute("""
                    CREATE TABLE IF NOT EXISTS monthly_pass_payments (
                        id BIGINT AUTO_INCREMENT PRIMARY KEY,
                        pass_id INT NOT NULL REFERENCES monthly_passes(id),
                        amount BIGINT NOT NULL,
                        paid_at TIMESTAMP NOT NULL,
                        payment_type VARCHAR(20) NOT NULL
                    )
                    """);
            s.execute("CREATE INDEX IF NOT EXISTS idx_monthly_pass_payments_paid_at ON monthly_pass_payments(paid_at)");
        }
    }

    private void backfillMonthlyPassPayments(Connection c) throws SQLException {
        // Legacy rows store only cumulative fees. Record that amount at the pass start date once.
        String timestampCast = factory.isSqlServer() ? "DATETIME2" : "TIMESTAMP";
        String sql = "INSERT INTO monthly_pass_payments(pass_id, amount, paid_at, payment_type) "
                + "SELECT m.id, m.fee_paid, CAST(m.start_date AS " + timestampCast + "), 'LEGACY' FROM monthly_passes m "
                + "WHERE m.fee_paid > 0 AND NOT EXISTS (SELECT 1 FROM monthly_pass_payments p WHERE p.pass_id = m.id)";
        try (Statement s = c.createStatement()) {
            s.executeUpdate(sql);
        }
    }

    private void seedSpotsIfNeeded(Connection c) throws SQLException {
        int total = count(c, "SELECT COUNT(*) FROM spots");
        if (total == 0) {
            try (PreparedStatement ins = c.prepareStatement(
                    "INSERT INTO spots(code, zone, type, status, occupied) VALUES(?, ?, ?, ?, ?)")) {
                addSpotBatch(ins, VehicleType.MOTORBIKE, 1, 15);
                addSpotBatch(ins, VehicleType.CAR, 1, 6);
                addSpotBatch(ins, VehicleType.ELECTRIC, 1, 4);
                ins.executeBatch();
            }
            return;
        }
        // Nếu DB cũ chỉ có 20 chỗ (M01..M15, O01..O05) chưa từng có xe điện thì bổ sung 4 ô Khu E
        int electricCount = count(c, "SELECT COUNT(*) FROM spots WHERE code LIKE 'E%'");
        if (electricCount == 0 && total == 20) {
            try (PreparedStatement ins = c.prepareStatement(
                    "INSERT INTO spots(code, zone, type, status, occupied) VALUES(?, ?, ?, ?, ?)")) {
                addSpotBatch(ins, VehicleType.ELECTRIC, 1, 4);
                ins.executeBatch();
            }
        }
    }

    private void addSpotBatch(PreparedStatement ins, VehicleType type, int from, int to) throws SQLException {
        for (int i = from; i <= to; i++) {
            ins.setString(1, String.format("%s%02d", type.getPrefix(), i));
            ins.setString(2, type.getDefaultZone());
            ins.setString(3, type.getLabel());
            ins.setString(4, SpotStatus.AVAILABLE.name());
            ins.setBoolean(5, false);
            ins.addBatch();
        }
    }

    private void seedPricingIfEmpty(Connection c) throws SQLException {
        if (count(c, "SELECT COUNT(*) FROM pricing_rules") > 0) {
            return;
        }
        String sql = "INSERT INTO pricing_rules(vehicle_type, hourly_rate, free_minutes, overnight_surcharge, daily_cap, monthly_price) VALUES(?,?,?,?,?,?)";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            addPricing(ps, VehicleType.MOTORBIKE, 5_000, 0, 10_000, 50_000, 120_000);
            addPricing(ps, VehicleType.CAR, 20_000, 0, 50_000, 200_000, 1_200_000);
            addPricing(ps, VehicleType.ELECTRIC, 3_000, 15, 5_000, 35_000, 80_000);
            ps.executeBatch();
        }
    }

    private void addPricing(PreparedStatement ps, VehicleType type, long hourly, int freeMin,
                            long overnight, long dailyCap, long monthly) throws SQLException {
        ps.setString(1, type.getLabel());
        ps.setLong(2, hourly);
        ps.setInt(3, freeMin);
        ps.setLong(4, overnight);
        ps.setLong(5, dailyCap);
        ps.setLong(6, monthly);
        ps.addBatch();
    }

    private void seedUsersIfEmpty(Connection c) throws SQLException {
        if (count(c, "SELECT COUNT(*) FROM users") > 0) {
            return;
        }
        String sql = "INSERT INTO users(username, password_hash, full_name, role, active, created_at) VALUES(?,?,?,?,?,?)";
        Timestamp now = Timestamp.valueOf(LocalDateTime.now());
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, "admin");
            ps.setString(2, PasswordUtil.hash("admin123"));
            ps.setString(3, "Quản trị viên");
            ps.setString(4, UserRole.ADMIN.name());
            ps.setBoolean(5, true);
            ps.setTimestamp(6, now);
            ps.addBatch();

            ps.setString(1, "nhanvien");
            ps.setString(2, PasswordUtil.hash("123456"));
            ps.setString(3, "Nhân viên trực cổng");
            ps.setString(4, UserRole.STAFF.name());
            ps.setBoolean(5, true);
            ps.setTimestamp(6, now);
            ps.addBatch();

            ps.executeBatch();
        }
    }

    private int count(Connection c, String sql) throws SQLException {
        try (Statement s = c.createStatement(); ResultSet rs = s.executeQuery(sql)) {
            return rs.next() ? rs.getInt(1) : 0;
        }
    }
}
