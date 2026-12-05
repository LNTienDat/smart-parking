package vn.edu.parking.ui;

import vn.edu.parking.config.ConnectionFactory;
import vn.edu.parking.config.DatabaseConfig;
import vn.edu.parking.config.DatabaseInitializer;
import vn.edu.parking.config.DemoDataSeeder;
import vn.edu.parking.service.AuthService;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;

/**
 * Cửa sổ đăng nhập chính (JFrame hiển thị ngay trên thanh Taskbar) tích hợp kiểm tra & chuyển đổi CSDL bất đồng bộ.
 */
public class LoginFrame extends JFrame {
    private final JTextField usernameField = new JTextField(18);
    private final JPasswordField passwordField = new JPasswordField(18);
    private final JLabel dbStatusLabel = new JLabel();
    private final JButton loginBtn = Theme.button("Đăng nhập", Theme.PRIMARY);
    private final JButton demoBtn = Theme.button("Dùng Demo Offline (H2)", Theme.WARNING);

    private final AuthService authService;
    private final ConnectionFactory factory;
    private final Runnable onLoginSuccess;
    private boolean dbReady;

    public LoginFrame(AuthService authService, ConnectionFactory factory, boolean alreadyInitialized,
                      Runnable onLoginSuccess) {
        super("Đăng nhập - Smart Parking");
        this.authService = authService;
        this.factory = factory;
        this.dbReady = alreadyInitialized;
        this.onLoginSuccess = onLoginSuccess;

        setSize(500, 470);
        setResizable(false);
        setLocationRelativeTo(null);
        setDefaultCloseOperation(EXIT_ON_CLOSE);
        Theme.applyAppIcon(this);
        setLayout(new BorderLayout());
        getContentPane().setBackground(Color.WHITE);

        JPanel top = new JPanel(new BorderLayout(0, 4));
        top.setBackground(Theme.BG_SIDEBAR);
        top.setBorder(new EmptyBorder(20, 24, 20, 24));
        JLabel title = new JLabel("SMART PARKING SYSTEM");
        title.setFont(new Font("Segoe UI", Font.BOLD, 20));
        title.setForeground(Color.WHITE);
        JLabel sub = new JLabel("Phần mềm quản lý bãi đỗ xe thông minh");
        sub.setFont(Theme.FONT_BODY);
        sub.setForeground(new Color(148, 163, 184));
        top.add(title, BorderLayout.NORTH);
        top.add(sub, BorderLayout.SOUTH);
        add(top, BorderLayout.NORTH);

        JPanel center = new JPanel(new BorderLayout(0, 12));
        center.setBackground(Color.WHITE);
        center.setBorder(new EmptyBorder(18, 26, 12, 26));

        dbStatusLabel.setOpaque(true);
        dbStatusLabel.setFont(new Font("Segoe UI", Font.BOLD, 12));
        dbStatusLabel.setBorder(new EmptyBorder(8, 12, 8, 12));
        center.add(dbStatusLabel, BorderLayout.NORTH);

        JPanel form = new JPanel(new GridBagLayout());
        form.setBackground(Color.WHITE);
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(5, 2, 5, 2);
        c.fill = GridBagConstraints.HORIZONTAL;
        c.weightx = 1;

        c.gridx = 0; c.gridy = 0;
        JLabel uLbl = new JLabel("Tên đăng nhập");
        uLbl.setFont(Theme.FONT_BOLD);
        form.add(uLbl, c);

        c.gridy = 1;
        usernameField.setFont(new Font("Segoe UI", Font.PLAIN, 14));
        usernameField.setText("admin");
        form.add(usernameField, c);

        c.gridy = 2;
        JLabel pLbl = new JLabel("Mật khẩu");
        pLbl.setFont(Theme.FONT_BOLD);
        form.add(pLbl, c);

        c.gridy = 3;
        passwordField.setFont(new Font("Segoe UI", Font.PLAIN, 14));
        passwordField.addActionListener(e -> attemptLogin());
        form.add(passwordField, c);

        c.gridy = 4;
        JLabel hint = new JLabel("<html><span style='color:#64748b;font-size:11px'>Tài khoản mặc định: <b>admin / admin123</b> (Quản trị) hoặc <b>nhanvien / 123456</b> (Nhân viên)</span></html>");
        form.add(hint, c);
        center.add(form, BorderLayout.CENTER);
        add(center, BorderLayout.CENTER);

        JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 12));
        footer.setBackground(Theme.MUTED_BG);
        footer.setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, Theme.BORDER));

        JButton dbBtn = Theme.secondaryButton("Cấu hình SQL Server");
        dbBtn.addActionListener(e -> openDbConfig());
        demoBtn.addActionListener(e -> switchToDemoMode());
        loginBtn.addActionListener(e -> attemptLogin());
        getRootPane().setDefaultButton(loginBtn);

        footer.add(dbBtn);
        footer.add(demoBtn);
        footer.add(loginBtn);
        add(footer, BorderLayout.SOUTH);

        if (alreadyInitialized) {
            updateDbBanner(null);
        } else {
            showConnectingBanner();
            initDatabaseAsync();
        }
        SwingUtilities.invokeLater(() -> {
            toFront();
            passwordField.requestFocusInWindow();
        });
    }

    private void showConnectingBanner() {
        dbStatusLabel.setText("● Đang kiểm tra kết nối cơ sở dữ liệu...");
        dbStatusLabel.setBackground(Theme.PRIMARY_SOFT);
        dbStatusLabel.setForeground(Theme.PRIMARY);
        loginBtn.setEnabled(false);
        demoBtn.setVisible(true);
    }

    private void initDatabaseAsync() {
        new SwingWorker<String, Void>() {
            @Override
            protected String doInBackground() {
                try {
                    new DatabaseInitializer(factory).initialize();
                    if (!factory.isSqlServer()) {
                        DemoDataSeeder.seed(factory);
                    }
                    return null;
                } catch (Exception ex) {
                    return ex.getMessage();
                }
            }

            @Override
            protected void done() {
                if (dbReady) {
                    return; // Người dùng đã chuyển sang Demo hoặc cấu hình thủ công trong lúc chờ
                }
                try {
                    String err = get();
                    dbReady = (err == null);
                    updateDbBanner(err);
                } catch (Exception ex) {
                    dbReady = false;
                    updateDbBanner(ex.getMessage());
                }
            }
        }.execute();
    }

    private void updateDbBanner(String errorMessage) {
        if (dbReady) {
            if (factory.isSqlServer()) {
                dbStatusLabel.setText("[OK] Đã kết nối Microsoft SQL Server (Sẵn sàng đăng nhập)");
                dbStatusLabel.setBackground(Theme.SUCCESS_SOFT);
                dbStatusLabel.setForeground(Theme.SUCCESS);
                demoBtn.setVisible(true);
            } else {
                dbStatusLabel.setText("[DEMO] Đang chạy chế độ Demo Offline (CSDL H2 kèm dữ liệu mẫu)");
                dbStatusLabel.setBackground(Theme.WARNING_SOFT);
                dbStatusLabel.setForeground(Theme.WARNING);
                demoBtn.setVisible(false);
            }
            loginBtn.setEnabled(true);
        } else {
            String shortErr = errorMessage != null && errorMessage.length() > 75
                    ? errorMessage.substring(0, 75) + "..."
                    : (errorMessage != null ? errorMessage : "Kiểm tra cấu hình SQL Server");
            dbStatusLabel.setText("<html>[LỖI] Chưa kết nối được SQL Server<br><span style='font-weight:normal;font-size:11px'>"
                    + shortErr + "</span></html>");
            dbStatusLabel.setBackground(Theme.DANGER_SOFT);
            dbStatusLabel.setForeground(Theme.DANGER);
            demoBtn.setVisible(true);
            loginBtn.setEnabled(false);
        }
    }

    private void openDbConfig() {
        DbConfigDialog dlg = new DbConfigDialog(this, factory);
        dlg.setVisible(true);
        if (dlg.isSaved()) {
            dbReady = true;
            updateDbBanner(null);
            passwordField.requestFocusInWindow();
        }
    }

    private void switchToDemoMode() {
        try {
            factory.updateConfig(new DatabaseConfig(
                    "jdbc:h2:mem:smart_parking_demo;DB_CLOSE_DELAY=-1", "sa", ""
            ));
            new DatabaseInitializer(factory).initialize();
            DemoDataSeeder.seed(factory);
            dbReady = true;
            updateDbBanner(null);
            passwordField.requestFocusInWindow();
        } catch (Exception ex) {
            Theme.showError(this, "Không khởi tạo được chế độ Demo: " + ex.getMessage());
        }
    }

    private void attemptLogin() {
        if (!dbReady) {
            Theme.showError(this, "Vui lòng cấu hình SQL Server hoặc chọn 'Dùng Demo Offline (H2)' trước khi đăng nhập.");
            return;
        }
        try {
            authService.login(usernameField.getText(), new String(passwordField.getPassword()));
            dispose();
            onLoginSuccess.run();
        } catch (Exception ex) {
            Theme.showError(this, ex.getMessage());
            passwordField.selectAll();
            passwordField.requestFocusInWindow();
        }
    }
}
