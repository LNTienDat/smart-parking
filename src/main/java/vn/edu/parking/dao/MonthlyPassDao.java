package vn.edu.parking.dao;

import vn.edu.parking.config.ConnectionFactory;
import vn.edu.parking.model.MonthlyPass;
import vn.edu.parking.model.VehicleType;
import vn.edu.parking.util.FormatUtil;

import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Truy xuất dữ liệu thẻ/vé tháng của khách hàng gửi xe cố định.
 */
public class MonthlyPassDao {
    private final ConnectionFactory factory;

    public MonthlyPassDao(ConnectionFactory factory) {
        this.factory = factory;
    }

    public List<MonthlyPass> findAll(String keyword) throws SQLException {
        StringBuilder sql = new StringBuilder("""
                SELECT m.id, m.plate, m.vehicle_type, m.owner_name, m.phone,
                       m.start_date, m.end_date, m.assigned_spot_id, p.code AS spot_code,
                       m.fee_paid, m.active
                FROM monthly_passes m
                LEFT JOIN spots p ON p.id = m.assigned_spot_id
                WHERE 1=1
                """);
        boolean hasKw = keyword != null && !keyword.isBlank();
        if (hasKw) {
            sql.append(" AND (" + PlateSql.key("m.plate") + " LIKE ? OR UPPER(m.owner_name) LIKE ? OR COALESCE(m.phone, '') LIKE ?)");
        }
        sql.append(" ORDER BY m.active DESC, m.end_date DESC");
        List<MonthlyPass> list = new ArrayList<>();
        try (Connection c = factory.getConnection();
             PreparedStatement ps = c.prepareStatement(sql.toString())) {
            if (hasKw) {
                String like = "%" + keyword.trim().toUpperCase() + "%";
                ps.setString(1, "%" + FormatUtil.plateKey(keyword) + "%");
                ps.setString(2, like);
                ps.setString(3, "%" + keyword.trim() + "%");
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(mapPass(rs));
                }
            }
        }
        return list;
    }

    public MonthlyPass findActivePassForPlate(Connection c, String plate, LocalDate onDate) throws SQLException {
        String sql = """
                SELECT m.id, m.plate, m.vehicle_type, m.owner_name, m.phone,
                       m.start_date, m.end_date, m.assigned_spot_id, p.code AS spot_code,
                       m.fee_paid, m.active
                FROM monthly_passes m
                LEFT JOIN spots p ON p.id = m.assigned_spot_id
                WHERE %s = ? AND m.active = ? AND m.start_date <= ? AND m.end_date >= ?
                ORDER BY m.end_date DESC
                """.formatted(PlateSql.key("m.plate"));
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, FormatUtil.plateKey(plate));
            ps.setBoolean(2, true);
            ps.setDate(3, Date.valueOf(onDate));
            ps.setDate(4, Date.valueOf(onDate));
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? mapPass(rs) : null;
            }
        }
    }

    public boolean hasActivePassAssignedToSpot(Connection c, int spotId, LocalDate onDate) throws SQLException {
        String sql = "SELECT COUNT(*) FROM monthly_passes WHERE assigned_spot_id = ? AND active = ? AND start_date <= ? AND end_date >= ?";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, spotId);
            ps.setBoolean(2, true);
            ps.setDate(3, Date.valueOf(onDate));
            ps.setDate(4, Date.valueOf(onDate));
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getInt(1) > 0;
            }
        }
    }

    public int createPass(MonthlyPass pass) throws SQLException {
        try (Connection c = factory.getConnection()) {
            return createPass(c, pass);
        }
    }

    public int createPass(Connection c, MonthlyPass pass) throws SQLException {
        String sql = """
                INSERT INTO monthly_passes(plate, vehicle_type, owner_name, phone, start_date, end_date, assigned_spot_id, fee_paid, active)
                VALUES(?, ?, ?, ?, ?, ?, ?, ?, ?)
                """;
        try (PreparedStatement ps = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, pass.getPlate());
            ps.setString(2, pass.getVehicleType().getLabel());
            ps.setString(3, pass.getOwnerName());
            ps.setString(4, pass.getPhone());
            ps.setDate(5, Date.valueOf(pass.getStartDate()));
            ps.setDate(6, Date.valueOf(pass.getEndDate()));
            if (pass.getAssignedSpotId() != null) {
                ps.setInt(7, pass.getAssignedSpotId());
            } else {
                ps.setNull(7, Types.INTEGER);
            }
            ps.setLong(8, pass.getFeePaid());
            ps.setBoolean(9, pass.isActive());
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) {
                    return keys.getInt(1);
                }
            }
        }
        return -1;
    }

    public void renewPass(int passId, LocalDate newStart, LocalDate newEnd, long additionalFee) throws SQLException {
        try (Connection c = factory.getConnection()) {
            renewPass(c, passId, newStart, newEnd, additionalFee);
        }
    }

    public void renewPass(Connection c, int passId, LocalDate newStart, LocalDate newEnd, long additionalFee) throws SQLException {
        String sql = "UPDATE monthly_passes SET start_date = ?, end_date = ?, fee_paid = fee_paid + ?, active = ? WHERE id = ?";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setDate(1, Date.valueOf(newStart));
            ps.setDate(2, Date.valueOf(newEnd));
            ps.setLong(3, additionalFee);
            ps.setBoolean(4, true);
            ps.setInt(5, passId);
            ps.executeUpdate();
        }
    }

    public void recordPayment(Connection c, int passId, long amount, LocalDateTime paidAt, String paymentType) throws SQLException {
        String sql = "INSERT INTO monthly_pass_payments(pass_id, amount, paid_at, payment_type) VALUES(?, ?, ?, ?)";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, passId);
            ps.setLong(2, amount);
            ps.setTimestamp(3, java.sql.Timestamp.valueOf(paidAt));
            ps.setString(4, paymentType);
            ps.executeUpdate();
        }
    }

    public void setActive(int passId, boolean active) throws SQLException {
        try (Connection c = factory.getConnection()) {
            setActive(c, passId, active);
        }
    }

    public void setActive(Connection c, int passId, boolean active) throws SQLException {
        String sql = "UPDATE monthly_passes SET active = ? WHERE id = ?";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setBoolean(1, active);
            ps.setInt(2, passId);
            ps.executeUpdate();
        }
    }

    public MonthlyPass findById(Connection c, int id, boolean forUpdate) throws SQLException {
        String hint = forUpdate && factory.isSqlServer() ? " WITH (UPDLOCK, ROWLOCK)" : "";
        String sql = "SELECT m.*, NULL AS spot_code FROM monthly_passes m" + hint + " WHERE m.id = ?"
                + (forUpdate && !factory.isSqlServer() ? " FOR UPDATE" : "");
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? mapPass(rs) : null;
            }
        }
    }

    public boolean hasOverlappingPass(Connection c, MonthlyPass pass, boolean bySpot) throws SQLException {
        String sql = "SELECT COUNT(*) FROM monthly_passes WHERE "
                + (bySpot ? "assigned_spot_id" : PlateSql.key("plate"))
                + " = ? AND active = ? AND start_date <= ? AND end_date >= ? AND id <> ?";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            if (bySpot) ps.setInt(1, pass.getAssignedSpotId());
            else ps.setString(1, FormatUtil.plateKey(pass.getPlate()));
            ps.setBoolean(2, true);
            ps.setDate(3, Date.valueOf(pass.getEndDate()));
            ps.setDate(4, Date.valueOf(pass.getStartDate()));
            ps.setInt(5, pass.getId());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getInt(1) > 0;
            }
        }
    }

    private MonthlyPass mapPass(ResultSet rs) throws SQLException {
        MonthlyPass pass = new MonthlyPass();
        pass.setId(rs.getInt("id"));
        pass.setPlate(rs.getString("plate"));
        pass.setVehicleType(VehicleType.fromLabel(rs.getString("vehicle_type")));
        pass.setOwnerName(rs.getString("owner_name"));
        pass.setPhone(rs.getString("phone"));
        pass.setStartDate(rs.getDate("start_date").toLocalDate());
        pass.setEndDate(rs.getDate("end_date").toLocalDate());
        int spotId = rs.getInt("assigned_spot_id");
        if (!rs.wasNull()) {
            pass.setAssignedSpotId(spotId);
            pass.setAssignedSpotCode(rs.getString("spot_code"));
        }
        pass.setFeePaid(rs.getLong("fee_paid"));
        pass.setActive(rs.getBoolean("active"));
        return pass;
    }
}
