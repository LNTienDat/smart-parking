package vn.edu.parking.config;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Properties;

/**
 * Quản lý thông số kết nối cơ sở dữ liệu (ưu tiên biến môi trường, kế đến file cấu hình người dùng).
 */
public class DatabaseConfig {
    public static final String DEFAULT_URL =
            "jdbc:sqlserver://localhost:1433;databaseName=smart_parking;encrypt=true;trustServerCertificate=true;";
    public static final String DEFAULT_USER = "parking_app";

    private static final Path CONFIG_PATH =
            Paths.get(System.getProperty("user.home"), ".smart-parking", "db.properties");

    private String url;
    private String user;
    private String password;

    public DatabaseConfig(String url, String user, String password) {
        this.url = url;
        this.user = user;
        this.password = password == null ? "" : password;
    }

    public static DatabaseConfig load() {
        Properties fileProps = new Properties();
        if (Files.exists(CONFIG_PATH)) {
            try (InputStream in = Files.newInputStream(CONFIG_PATH)) {
                fileProps.load(in);
            } catch (IOException ignored) {
            }
        }

        String url = pick(System.getenv("PARKING_DB_URL"), fileProps.getProperty("db.url"), DEFAULT_URL);
        String user = pick(System.getenv("PARKING_DB_USER"), fileProps.getProperty("db.user"), DEFAULT_USER);
        String password = pick(System.getenv("PARKING_DB_PASSWORD"), fileProps.getProperty("db.password"), "");
        return new DatabaseConfig(url, user, password);
    }

    public static void save(DatabaseConfig config) throws IOException {
        Files.createDirectories(CONFIG_PATH.getParent());
        Properties props = new Properties();
        props.setProperty("db.url", config.getUrl());
        props.setProperty("db.user", config.getUser());
        props.setProperty("db.password", config.getPassword());
        try (OutputStream out = Files.newOutputStream(CONFIG_PATH)) {
            props.store(out, "Smart Parking SQL Server Configuration");
        }
    }

    private static String pick(String envVal, String fileVal, String fallback) {
        if (envVal != null && !envVal.isBlank()) {
            return envVal.trim();
        }
        if (fileVal != null && !fileVal.isBlank()) {
            return fileVal.trim();
        }
        return fallback;
    }

    public String getUrl() {
        return url;
    }

    public void setUrl(String url) {
        this.url = url;
    }

    public String getUser() {
        return user;
    }

    public void setUser(String user) {
        this.user = user;
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password == null ? "" : password;
    }
}
