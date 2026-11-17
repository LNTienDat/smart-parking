package vn.edu.parking.ui;

import vn.edu.parking.config.ConnectionFactory;
import vn.edu.parking.service.AuthService;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;

/**
 * Màn hình đăng nhập phân quyền vào hệ thống Smart Parking.
 */
public class LoginDialog extends JDialog {
    private final JTextField usernameField = new JTextField(18);
    private final JPasswordField passwordField = new JPasswordField(18);
    private final AuthService authService;
    private final ConnectionFactory factory;
    private boolean authenticated = false;

    public LoginDialog(Frame owner, AuthService authService, ConnectionFactory factory) {
        super(owner, "Đăng nhập - Smart Parking", true);
        this.authService = authService;
        this.factory = factory;

        setSize(440, 390);
        setResizable(false);
        setLocationRelativeTo(owner);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setLayout(new BorderLayout());
        getContentPane().setBackground(Color.WHITE);

        JPanel top = new JPanel(new BorderLayout(0, 4));
        top.setBackground(Theme.BG_SIDEBAR);
        top.setBorder(new EmptyBorder(22, 24, 22, 24));
        JLabel title = new JLabel("SMART PARKING SYSTEM");
        title.setFont(new Font("Segoe UI", Font.BOLD, 20));
        title.setForeground(Color.WHITE);
        JLabel sub = new JLabel("Phần mềm quản lý bãi đỗ xe thông minh");
        sub.setFont(Theme.FONT_BODY);
        sub.setForeground(new Color(148, 163, 184));
        top.add(title, BorderLayout.NORTH);
        top.add(sub, BorderLayout.SOUTH);
        add(top, BorderLayout.NORTH);

        JPanel form = new JPanel(new GridBagLayout());
        form.setBackground(Color.WHITE);
        form.setBorder(new EmptyBorder(22, 28, 12, 28));
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(6, 4, 6, 4);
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
        JLabel hint = new JLabel("<html><span style='color:#64748b;font-size:11px'>Mặc định: <b>admin / admin123</b> (Quản trị) hoặc <b>nhanvien / 123456</b> (Nhân viên)</span></html>");
        form.add(hint, c);
        add(form, BorderLayout.CENTER);

        JPanel footer = new JPanel(new BorderLayout(10, 0));
        footer.setBackground(Theme.MUTED_BG);
        footer.setBorder(new EmptyBorder(12, 24, 12, 24));
        JButton dbBtn = Theme.secondaryButton("Cấu hình DB");
        dbBtn.addActionListener(e -> {
            DbConfigDialog dlg = new DbConfigDialog(this, factory);
            dlg.setVisible(true);
        });
        JButton loginBtn = Theme.button("Đăng nhập", Theme.PRIMARY);
        loginBtn.addActionListener(e -> attemptLogin());
        getRootPane().setDefaultButton(loginBtn);

        footer.add(dbBtn, BorderLayout.WEST);
        footer.add(loginBtn, BorderLayout.EAST);
        add(footer, BorderLayout.SOUTH);
    }

    private void attemptLogin() {
        try {
            authService.login(usernameField.getText(), new String(passwordField.getPassword()));
            authenticated = true;
            dispose();
        } catch (Exception ex) {
            Theme.showError(this, ex.getMessage());
            passwordField.selectAll();
            passwordField.requestFocusInWindow();
        }
    }

    public boolean isAuthenticated() {
        return authenticated;
    }
}
