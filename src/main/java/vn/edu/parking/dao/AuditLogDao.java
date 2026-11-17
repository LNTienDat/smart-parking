package vn.edu.parking.dao;

import vn.edu.parking.config.ConnectionFactory;
import vn.edu.parking.model.AuditLog;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Lưu và truy vấn nhật ký thao tác hệ thống.
 */
public class AuditLogDao {
    private final ConnectionFactory factory;

    public AuditLogDao(ConnectionFactory factory) {
        this.factory = factory;
    }

    public void log(String username, String action, String details) {
        String sql = "INSERT INTO audit_logs(username, action, details, created_at) VALUES(?,?,?,?)";
        try (Connection c = factory.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, username != null ? username : "system");
            ps.setString(2, action);
            ps.setString(3, details);
            ps.setTimestamp(4, Timestamp.valueOf(LocalDateTime.now()));
            ps.executeUpdate();
        } catch (SQLException ignored) {
            // Không làm gián đoạn luồng chính nếu ghi audit log gặp lỗi phụ
        }
    }

    public List<AuditLog> findRecent(int limit) throws SQLException {
        String sql = factory.isSqlServer()
                ? "SELECT TOP (?) id, username, action, details, created_at FROM audit_logs ORDER BY id DESC"
                : "SELECT id, username, action, details, created_at FROM audit_logs ORDER BY id DESC LIMIT ?";
        List<AuditLog> logs = new ArrayList<>();
        try (Connection c = factory.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Timestamp ts = rs.getTimestamp("created_at");
                    logs.add(new AuditLog(
                            rs.getLong("id"),
                            rs.getString("username"),
                            rs.getString("action"),
                            rs.getString("details"),
                            ts != null ? ts.toLocalDateTime() : null
                    ));
                }
            }
        }
        return logs;
    }
}
