package vn.edu.parking.dao;

import vn.edu.parking.config.ConnectionFactory;
import vn.edu.parking.model.UserAccount;
import vn.edu.parking.model.UserRole;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Quản lý tài khoản nhân viên và quản trị viên.
 */
public class UserDao {
    private final ConnectionFactory factory;

    public UserDao(ConnectionFactory factory) {
        this.factory = factory;
    }

    public UserAccount findByUsername(String username) throws SQLException {
        String sql = "SELECT id, username, password_hash, full_name, role, active, created_at FROM users WHERE LOWER(username) = LOWER(?)";
        try (Connection c = factory.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, username.trim());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? mapUser(rs) : null;
            }
        }
    }

    public List<UserAccount> findAll() throws SQLException {
        String sql = "SELECT id, username, password_hash, full_name, role, active, created_at FROM users ORDER BY id ASC";
        List<UserAccount> list = new ArrayList<>();
        try (Connection c = factory.getConnection();
             Statement st = c.createStatement();
             ResultSet rs = st.executeQuery(sql)) {
            while (rs.next()) {
                list.add(mapUser(rs));
            }
        }
        return list;
    }

    public void createUser(String username, String passwordHash, String fullName, UserRole role) throws SQLException {
        String sql = "INSERT INTO users(username, password_hash, full_name, role, active, created_at) VALUES(?,?,?,?,?,?)";
        try (Connection c = factory.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, username.trim().toLowerCase());
            ps.setString(2, passwordHash);
            ps.setString(3, fullName.trim());
            ps.setString(4, role.name());
            ps.setBoolean(5, true);
            ps.setTimestamp(6, Timestamp.valueOf(LocalDateTime.now()));
            ps.executeUpdate();
        }
    }

    public void updateRoleAndStatus(int userId, UserRole role, boolean active) throws SQLException {
        String sql = "UPDATE users SET role = ?, active = ? WHERE id = ?";
        factory.inWriteTransaction(c -> {
            // Giữ ít nhất một quản trị viên hoạt động, kể cả khi hai máy cập nhật cùng lúc.
            if (!active || role != UserRole.ADMIN) {
                try (PreparedStatement check = c.prepareStatement(
                        "SELECT COUNT(*) FROM users WHERE role = 'ADMIN' AND active = ? AND id <> ?")) {
                    check.setBoolean(1, true);
                    check.setInt(2, userId);
                    try (ResultSet rs = check.executeQuery()) {
                        if (rs.next() && rs.getInt(1) == 0) {
                            throw new IllegalStateException("Phải giữ ít nhất một Quản trị viên đang hoạt động.");
                        }
                    }
                }
            }
          try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, role.name());
            ps.setBoolean(2, active);
            ps.setInt(3, userId);
            if (ps.executeUpdate() != 1) throw new IllegalArgumentException("Tài khoản không còn tồn tại.");
          }
          return null;
        });
    }

    public void updatePassword(int userId, String passwordHash) throws SQLException {
        String sql = "UPDATE users SET password_hash = ? WHERE id = ?";
        try (Connection c = factory.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, passwordHash);
            ps.setInt(2, userId);
            if (ps.executeUpdate() != 1) throw new IllegalArgumentException("Tài khoản không còn tồn tại.");
        }
    }

    private UserAccount mapUser(ResultSet rs) throws SQLException {
        UserAccount u = new UserAccount();
        u.setId(rs.getInt("id"));
        u.setUsername(rs.getString("username"));
        u.setPasswordHash(rs.getString("password_hash"));
        u.setFullName(rs.getString("full_name"));
        u.setRole(UserRole.fromCode(rs.getString("role")));
        u.setActive(rs.getBoolean("active"));
        Timestamp ts = rs.getTimestamp("created_at");
        if (ts != null) {
            u.setCreatedAt(ts.toLocalDateTime());
        }
        return u;
    }
}
