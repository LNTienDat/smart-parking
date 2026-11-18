package vn.edu.parking;

import com.formdev.flatlaf.FlatLightLaf;
import vn.edu.parking.config.ConnectionFactory;
import vn.edu.parking.config.DatabaseConfig;
import vn.edu.parking.dao.AuditLogDao;
import vn.edu.parking.dao.MonthlyPassDao;
import vn.edu.parking.dao.PricingDao;
import vn.edu.parking.dao.SessionDao;
import vn.edu.parking.dao.SpotDao;
import vn.edu.parking.dao.UserDao;
import vn.edu.parking.service.AuthService;
import vn.edu.parking.service.ParkingService;
import vn.edu.parking.service.PricingService;
import vn.edu.parking.ui.LoginFrame;
import vn.edu.parking.ui.MainFrame;

import javax.swing.*;
import java.util.Arrays;

/**
 * Điểm khởi chạy chính của phần mềm Quản lý bãi đỗ xe thông minh (Smart Parking).
 */
public class ParkingApp {

    public static void main(String[] args) {
        boolean forceDemo = args != null && Arrays.asList(args).contains("--demo");
        SwingUtilities.invokeLater(() -> {
            setupLookAndFeel();
            launchApp(forceDemo);
        });
    }

    private static void setupLookAndFeel() {
        try {
            FlatLightLaf.setup();
            UIManager.put("Button.arc", 8);
            UIManager.put("Component.arc", 8);
            UIManager.put("TextComponent.arc", 8);
            UIManager.put("ScrollBar.showButtons", false);
        } catch (Exception e) {
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
            } catch (Exception ignored) {
            }
        }
    }

    private static void launchApp(boolean forceDemo) {
        DatabaseConfig config = forceDemo
                ? new DatabaseConfig("jdbc:h2:mem:smart_parking_demo;DB_CLOSE_DELAY=-1", "sa", "")
                : DatabaseConfig.load();
        ConnectionFactory factory = new ConnectionFactory(config);

        SpotDao spotDao = new SpotDao(factory);
        SessionDao sessionDao = new SessionDao(factory);
        PricingDao pricingDao = new PricingDao(factory);
        MonthlyPassDao monthlyPassDao = new MonthlyPassDao(factory);
        UserDao userDao = new UserDao(factory);
        AuditLogDao auditLogDao = new AuditLogDao(factory);

        PricingService pricingService = new PricingService();
        AuthService authService = new AuthService(userDao, auditLogDao);
        ParkingService parkingService = new ParkingService(
                factory, spotDao, sessionDao, pricingDao, monthlyPassDao, auditLogDao, pricingService
        );

        showLoginThenMain(factory, authService, parkingService, monthlyPassDao, auditLogDao, false);
    }

    private static void showLoginThenMain(ConnectionFactory factory, AuthService authService,
                                          ParkingService parkingService, MonthlyPassDao monthlyPassDao,
                                          AuditLogDao auditLogDao, boolean alreadyInitialized) {
        LoginFrame login = new LoginFrame(authService, factory, alreadyInitialized, () -> {
            MainFrame frame = new MainFrame(
                    factory,
                    authService,
                    parkingService,
                    monthlyPassDao,
                    auditLogDao,
                    () -> SwingUtilities.invokeLater(() ->
                            showLoginThenMain(factory, authService, parkingService, monthlyPassDao, auditLogDao, true))
            );
            frame.setVisible(true);
        });
        login.setVisible(true);
    }
}
