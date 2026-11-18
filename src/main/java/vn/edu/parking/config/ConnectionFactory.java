package vn.edu.parking.config;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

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
