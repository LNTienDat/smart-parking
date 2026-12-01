package vn.edu.parking.config;

import vn.edu.parking.model.VehicleType;

import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Tạo dữ liệu mẫu phục vụ chế độ Demo Offline (khi chưa kết nối SQL Server).
 */
public final class DemoDataSeeder {
    private DemoDataSeeder() {
    }

    public static void seed(ConnectionFactory factory) throws SQLException {
        if (factory.isSqlServer()) {
            return;
        }
        try (Connection c = factory.getConnection()) {
            try (Statement s = c.createStatement();
                 ResultSet rs = s.executeQuery("SELECT COUNT(*) FROM sessions")) {
                if (rs.next() && rs.getInt(1) > 0) {
                    return;
                }
            }

            // 1. Tạo 2 vé tháng mẫu
            Integer o05Id = findSpotId(c, "O05");
            insertPass(c, "51H-886.99", VehicleType.CAR, "Nguyễn Minh Tuấn", "0909112233",
                    LocalDate.now().minusDays(10), LocalDate.now().plusDays(20), o05Id, 1_200_000);
            insertPass(c, "59A1-684.21", VehicleType.MOTORBIKE, "Trần Thị Lan", "0912334455",
                    LocalDate.now().minusDays(25), LocalDate.now().plusDays(3), null, 120_000);
            if (o05Id != null) {
                setSpotStatus(c, o05Id, "RESERVED", false);
            }

            // Đặt 1 ô bảo trì mẫu (M15)
            Integer m15Id = findSpotId(c, "M15");
            if (m15Id != null) {
                setSpotStatus(c, m15Id, "MAINTENANCE", false);
            }

            // 2. Tạo 12 lượt đã hoàn tất trong 7 ngày qua để biểu đồ doanh thu trực quan
            LocalDateTime now = LocalDateTime.now();
            String[][] completedSamples = {
                    {"SP-DEMO-01", "59P2-112.34", "Xe máy", "M04", "6", "10000", "Tiền mặt"},
                    {"SP-DEMO-02", "51K-369.88", "Ô tô", "O02", "6", "80000", "Chuyển khoản QR"},
                    {"SP-DEMO-03", "29E1-779.12", "Xe máy", "M05", "5", "15000", "Tiền mặt"},
                    {"SP-DEMO-04", "30G-452.18", "Ô tô", "O03", "4", "120000", "Chuyển khoản QR"},
                    {"SP-DEMO-05", "59MD1-102.45", "Xe điện", "E02", "4", "9000", "Tiền mặt"},
                    {"SP-DEMO-06", "43A-719.05", "Ô tô", "O04", "3", "160000", "Chuyển khoản QR"},
                    {"SP-DEMO-07", "51N3-918.04", "Xe máy", "M06", "2", "20000", "Tiền mặt"},
                    {"SP-DEMO-08", "29A-904.26", "Ô tô", "O02", "1", "100000", "Chuyển khoản QR"},
                    {"SP-DEMO-09", "60B2-512.39", "Xe máy", "M07", "1", "15000", "Tiền mặt"},
                    {"SP-DEMO-10", "51E-208.16", "Xe điện", "E03", "0", "12000", "Chuyển khoản QR"},
                    {"SP-DEMO-11", "43C1-204.55", "Xe máy", "M08", "0", "20000", "Tiền mặt"},
                    {"SP-DEMO-12", "60A-551.12", "Ô tô", "O03", "0", "80000", "Chuyển khoản QR"}
            };
            for (String[] row : completedSamples) {
                Integer spotId = findSpotId(c, row[3]);
                if (spotId == null) continue;
                int daysAgo = Integer.parseInt(row[4]);
                LocalDateTime out = now.minusDays(daysAgo).withHour(16).withMinute(15);
                if (daysAgo == 0 && out.isAfter(now)) {
                    out = now.minusMinutes(20);
                }
                LocalDateTime in = out.minusHours(3);
                insertCompleted(c, row[0], row[1], row[2], spotId, in, out, Long.parseLong(row[5]), row[6]);
            }

            // 3. Tạo 5 xe đang gửi hiện tại trong bãi
            insertParked(c, "SP-LIVE-101", "59A1-684.21", "Xe máy", "M01", now.minusHours(2).minusMinutes(15), true);
            insertParked(c, "SP-LIVE-102", "59T1-456.78", "Xe máy", "M02", now.minusMinutes(45), false);
            insertParked(c, "SP-LIVE-103", "51H-555.66", "Ô tô", "O01", now.minusHours(3).minusMinutes(10), false);
            insertParked(c, "SP-LIVE-104", "51H-886.99", "Ô tô", "O05", now.minusHours(1).minusMinutes(5), true);
            insertParked(c, "SP-LIVE-105", "59MD2-888.11", "Xe điện", "E01", now.minusMinutes(55), false);

            try (Statement s = c.createStatement()) {
                s.executeUpdate("INSERT INTO monthly_pass_payments(pass_id, amount, paid_at, payment_type) "
                        + "SELECT m.id, m.fee_paid, CAST(m.start_date AS TIMESTAMP), 'LEGACY' FROM monthly_passes m "
                        + "WHERE m.fee_paid > 0 AND NOT EXISTS (SELECT 1 FROM monthly_pass_payments p WHERE p.pass_id = m.id)");
            }
        }
    }

    private static Integer findSpotId(Connection c, String code) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT id FROM spots WHERE code = ?")) {
            ps.setString(1, code);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : null;
            }
        }
    }

    private static void setSpotStatus(Connection c, int spotId, String status, boolean occupied) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("UPDATE spots SET status = ?, occupied = ? WHERE id = ?")) {
            ps.setString(1, status);
            ps.setBoolean(2, occupied);
            ps.setInt(3, spotId);
            ps.executeUpdate();
        }
    }

    private static void insertPass(Connection c, String plate, VehicleType type, String owner, String phone,
                                   LocalDate start, LocalDate end, Integer spotId, long fee) throws SQLException {
        String sql = "INSERT INTO monthly_passes(plate, vehicle_type, owner_name, phone, start_date, end_date, assigned_spot_id, fee_paid, active) VALUES(?,?,?,?,?,?,?,?,?)";
        int passId = -1;
        try (PreparedStatement ps = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, plate);
            ps.setString(2, type.getLabel());
            ps.setString(3, owner);
            ps.setString(4, phone);
            ps.setDate(5, Date.valueOf(start));
            ps.setDate(6, Date.valueOf(end));
            if (spotId != null) ps.setInt(7, spotId);
            else ps.setNull(7, java.sql.Types.INTEGER);
            ps.setLong(8, fee);
            ps.setBoolean(9, true);
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) {
                    passId = keys.getInt(1);
                }
            }
        }
        if (passId > 0 && fee > 0) {
            try (PreparedStatement pay = c.prepareStatement(
                    "INSERT INTO monthly_pass_payments(pass_id, amount, paid_at, payment_type) VALUES(?,?,?,?)")) {
                pay.setInt(1, passId);
                pay.setLong(2, fee);
                pay.setTimestamp(3, Timestamp.valueOf(start.atTime(9, 0)));
                pay.setString(4, "REGISTER");
                pay.executeUpdate();
            }
        }
    }

    private static void insertCompleted(Connection c, String ticket, String plate, String type, int spotId,
                                        LocalDateTime in, LocalDateTime out, long fee, String method) throws SQLException {
        String sql = "INSERT INTO sessions(ticket_code, plate, type, spot_id, checkin, checkout, fee, status, is_monthly_pass, payment_method, operator_in, operator_out) VALUES(?,?,?,?,?,?,?,'COMPLETED',?,?,?,?)";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, ticket);
            ps.setString(2, plate);
            ps.setString(3, type);
            ps.setInt(4, spotId);
            ps.setTimestamp(5, Timestamp.valueOf(in));
            ps.setTimestamp(6, Timestamp.valueOf(out));
            ps.setLong(7, fee);
            ps.setBoolean(8, false);
            ps.setString(9, method);
            ps.setString(10, "nhanvien");
            ps.setString(11, "nhanvien");
            ps.executeUpdate();
        }
    }

    private static void insertParked(Connection c, String ticket, String plate, String type, String spotCode,
                                     LocalDateTime in, boolean monthly) throws SQLException {
        Integer spotId = findSpotId(c, spotCode);
        if (spotId == null) return;
        String sql = "INSERT INTO sessions(ticket_code, plate, type, spot_id, checkin, fee, status, is_monthly_pass, payment_method, operator_in) VALUES(?,?,?,?,?,0,'PARKED',?,?,?)";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, ticket);
            ps.setString(2, plate);
            ps.setString(3, type);
            ps.setInt(4, spotId);
            ps.setTimestamp(5, Timestamp.valueOf(in));
            ps.setBoolean(6, monthly);
            ps.setString(7, monthly ? "Vé tháng" : "Tiền mặt");
            ps.setString(8, "nhanvien");
            ps.executeUpdate();
        }
        setSpotStatus(c, spotId, "OCCUPIED", true);
    }
}
