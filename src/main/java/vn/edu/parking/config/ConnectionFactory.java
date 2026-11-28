package vn.edu.parking.config;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.PreparedStatement;
import java.sql.ResultSet;

/**
 * Factory cung cấp kết nối JDBC (hỗ trợ SQL Server cho thực tế và H2 cho unit test).
 */
public class ConnectionFactory {
    private DatabaseConfig config;

    public ConnectionFactory(DatabaseConfig config) {
        this.config = config;
        DriverManager.setLoginTimeout(5);
        loadDriver(config.getUrl());
    }

    public synchronized void updateConfig(DatabaseConfig config) {
        this.config = config;
        loadDriver(config.getUrl());
    }

    public synchronized DatabaseConfig getConfig() {
        return config;
    }

    public synchronized Connection getConnection() throws SQLException {
        return DriverManager.getConnection(config.getUrl(), config.getUser(), config.getPassword());
    }

    public synchronized boolean isSqlServer() {
        return config.getUrl() != null && config.getUrl().toLowerCase().startsWith("jdbc:sqlserver:");
    }

    public void testConnection() throws SQLException {
        try (Connection c = getConnection()) {
            if (!c.isValid(3)) {
                throw new SQLException("Kết nối không hợp lệ.");
            }
        }
    }

    /** Khóa được cả trường hợp bản ghi biển số chưa tồn tại, giữa nhiều kết nối/máy. */
    public void lockForWrite(Connection c) throws SQLException {
        String sql = isSqlServer()
                ? "SELECT id FROM parking_mutex WITH (UPDLOCK, HOLDLOCK) WHERE id = 1"
                : "SELECT id FROM parking_mutex WHERE id = 1 FOR UPDATE";
        try (PreparedStatement ps = c.prepareStatement(sql); ResultSet rs = ps.executeQuery()) {
            if (!rs.next()) throw new SQLException("Chưa khởi tạo khóa giao dịch. Vui lòng khởi tạo lại CSDL.");
        }
    }

    @FunctionalInterface
    public interface SqlWork<T> { T run(Connection c) throws SQLException; }

    public <T> T inWriteTransaction(SqlWork<T> work) throws SQLException {
        try (Connection c = getConnection()) {
            c.setAutoCommit(false);
            try {
                lockForWrite(c);
                T result = work.run(c);
                c.commit();
                return result;
            } catch (SQLException | RuntimeException ex) {
                try { c.rollback(); } catch (SQLException rollbackError) { ex.addSuppressed(rollbackError); }
                throw ex;
            }
        }
    }

    private void loadDriver(String url) {
        try {
            if (url != null && url.toLowerCase().startsWith("jdbc:sqlserver:")) {
                Class.forName("com.microsoft.sqlserver.jdbc.SQLServerDriver");
            }
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException("Không tìm thấy SQL Server JDBC Driver.", e);
        }
    }
}
