package vn.edu.parking.ui;

import vn.edu.parking.config.ConnectionFactory;
import vn.edu.parking.config.DatabaseConfig;
import vn.edu.parking.config.DatabaseInitializer;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;

/**
 * Hộp thoại cấu hình và kiểm tra kết nối Microsoft SQL Server trực tiếp trên giao diện.
 */
public class DbConfigDialog extends JDialog {
    private final JTextField urlField = new JTextField(34);
    private final JTextField userField = new JTextField(20);
    private final JPasswordField passField = new JPasswordField(20);
    private final ConnectionFactory factory;
    private boolean saved = false;

    public DbConfigDialog(Window owner, ConnectionFactory factory) {
        super(owner, "Cấu hình kết nối SQL Server", ModalityType.APPLICATION_MODAL);
        this.factory = factory;

        DatabaseConfig cfg = factory.getConfig();
        urlField.setText(cfg.getUrl());
        userField.setText(cfg.getUser());
        passField.setText(cfg.getPassword());

        setSize(560, 320);
        setLocationRelativeTo(owner);
        Theme.applyAppIcon(this);
        setLayout(new BorderLayout());
        getContentPane().setBackground(Color.WHITE);

        JPanel header = new JPanel(new BorderLayout());
        header.setBackground(Theme.BG_SIDEBAR);
        header.setBorder(new EmptyBorder(14, 20, 14, 20));
        JLabel title = new JLabel("Cấu hình kết nối cơ sở dữ liệu SQL Server");
        title.setFont(Theme.FONT_SUBTITLE);
        title.setForeground(Color.WHITE);
        header.add(title);
        add(header, BorderLayout.NORTH);

        JPanel form = new JPanel(new GridBagLayout());
        form.setBackground(Color.WHITE);
        form.setBorder(new EmptyBorder(18, 22, 12, 22));
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(7, 7, 7, 7);
        c.anchor = GridBagConstraints.WEST;
        c.fill = GridBagConstraints.HORIZONTAL;

        c.gridx = 0; c.gridy = 0; c.weightx = 0;
        form.add(new JLabel("JDBC URL:"), c);
        c.gridx = 1; c.weightx = 1;
        form.add(urlField, c);

        c.gridx = 0; c.gridy = 1; c.weightx = 0;
        form.add(new JLabel("Tài khoản SQL:"), c);
        c.gridx = 1; c.weightx = 1;
        form.add(userField, c);

        c.gridx = 0; c.gridy = 2; c.weightx = 0;
        form.add(new JLabel("Mật khẩu:"), c);
        c.gridx = 1; c.weightx = 1;
        form.add(passField, c);

        c.gridx = 1; c.gridy = 3;
        JLabel note = new JLabel("<html><span style='color:#64748b'>Gợi ý: Đảm bảo đã bật TCP/IP cổng 1433 và tạo database smart_parking.</span></html>");
        form.add(note, c);
        add(form, BorderLayout.CENTER);

        JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 12));
        footer.setBackground(Theme.MUTED_BG);
        JButton testBtn = Theme.secondaryButton("Kiểm tra kết nối");
        testBtn.addActionListener(e -> test());
        JButton saveBtn = Theme.button("Lưu & Khởi tạo bảng", Theme.PRIMARY);
        saveBtn.addActionListener(e -> saveAndInit());
        JButton cancelBtn = Theme.secondaryButton("Đóng");
        cancelBtn.addActionListener(e -> dispose());

        footer.add(testBtn);
        footer.add(saveBtn);
        footer.add(cancelBtn);
        add(footer, BorderLayout.SOUTH);
    }

    private DatabaseConfig readForm() {
        return new DatabaseConfig(
                urlField.getText().trim(),
                userField.getText().trim(),
                new String(passField.getPassword())
        );
    }

    private void test() {
        try {
            ConnectionFactory probe = new ConnectionFactory(readForm());
            probe.testConnection();
            Theme.showInfo(this, "Kết nối SQL Server thành công!");
        } catch (Exception ex) {
            Theme.showError(this, "Không kết nối được SQL Server:\n" + ex.getMessage());
        }
    }

    private void saveAndInit() {
        DatabaseConfig cfg = readForm();
        try {
            ConnectionFactory probe = new ConnectionFactory(cfg);
            probe.testConnection();
            new DatabaseInitializer(probe).initialize();
            DatabaseConfig.save(cfg);
            factory.updateConfig(cfg);
            saved = true;
            Theme.showInfo(this, "Đã lưu cấu hình và khởi tạo cơ sở dữ liệu thành công!");
            dispose();
        } catch (Exception ex) {
            Theme.showError(this, "Lỗi kết nối hoặc khởi tạo CSDL:\n" + ex.getMessage());
        }
    }

    public boolean isSaved() {
        return saved;
    }
}
