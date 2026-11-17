package vn.edu.parking;

import com.formdev.flatlaf.FlatLightLaf;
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
import vn.edu.parking.service.AuthService;
import vn.edu.parking.service.ParkingService;
import vn.edu.parking.service.PricingService;
import vn.edu.parking.ui.DbConfigDialog;
import vn.edu.parking.ui.LoginDialog;
import vn.edu.parking.ui.MainFrame;

import javax.swing.*;

/**
 * Điểm khởi chạy chính của phần mềm Quản lý bãi đỗ xe thông minh (Smart Parking).
 */
public class ParkingApp {

    public static void main(String[] args) {
        boolean forceDemo = args != null && java.util.Arrays.asList(args).contains("--demo");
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

        if (!ensureDatabaseReady(factory)) {
            return;
        }
        if (!factory.isSqlServer()) {
            try {
                DemoDataSeeder.seed(factory);
            } catch (Exception ignored) {
            }
        }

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

        showLoginThenMain(factory, authService, parkingService, monthlyPassDao, auditLogDao);
    }

    private static boolean ensureDatabaseReady(ConnectionFactory factory) {
        while (true) {
            try {
                new DatabaseInitializer(factory).initialize();
                return true;
            } catch (Exception ex) {
                int choice = JOptionPane.showOptionDialog(
                        null,
                        "Không kết nối được cơ sở dữ liệu SQL Server.\n"
                                + "Vui lòng kiểm tra SQL Server đang chạy (TCP/IP 1433) và cấu hình tài khoản kết nối,\n"
                                + "hoặc chọn chạy thử ở chế độ Demo Offline (CSDL H2 kèm dữ liệu mẫu).\n\n"
                                + "Chi tiết: " + ex.getMessage(),
                        "Kết nối cơ sở dữ liệu",
                        JOptionPane.YES_NO_CANCEL_OPTION,
                        JOptionPane.WARNING_MESSAGE,
                        null,
                        new String[]{"Cấu hình SQL Server", "Chạy thử Demo Offline (H2)", "Thoát"},
                        "Cấu hình SQL Server"
                );
                if (choice == 1) {
                    factory.updateConfig(new DatabaseConfig(
                            "jdbc:h2:mem:smart_parking_demo;DB_CLOSE_DELAY=-1", "sa", ""
                    ));
                    continue;
                }
                if (choice != 0) {
                    return false;
                }
                DbConfigDialog cfgDlg = new DbConfigDialog(null, factory);
                cfgDlg.setVisible(true);
                if (!cfgDlg.isSaved()) {
                    return false;
                }
            }
        }
    }

    private static void showLoginThenMain(ConnectionFactory factory, AuthService authService,
                                          ParkingService parkingService, MonthlyPassDao monthlyPassDao,
                                          AuditLogDao auditLogDao) {
        LoginDialog login = new LoginDialog(null, authService, factory);
        login.setVisible(true);
        if (!login.isAuthenticated()) {
            System.exit(0);
            return;
        }

        MainFrame frame = new MainFrame(
                factory,
                authService,
                parkingService,
                monthlyPassDao,
                auditLogDao,
                () -> SwingUtilities.invokeLater(() ->
                        showLoginThenMain(factory, authService, parkingService, monthlyPassDao, auditLogDao))
        );
        frame.setVisible(true);
    }
}
