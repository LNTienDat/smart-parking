package vn.edu.parking.ui;

import vn.edu.parking.dao.AuditLogDao;
import vn.edu.parking.model.AuditLog;
import vn.edu.parking.model.PricingRule;
import vn.edu.parking.model.UserAccount;
import vn.edu.parking.model.UserRole;
import vn.edu.parking.model.VehicleType;
import vn.edu.parking.service.AuthService;
import vn.edu.parking.service.ParkingService;
import vn.edu.parking.util.FormatUtil;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.util.EnumMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Cấu hình quản trị: Bảng giá linh hoạt, Quản lý tài khoản và Nhật ký thao tác hệ thống.
 */
public class AdminSettingsPanel extends JPanel {
    private final ParkingService parkingService;
    private final AuthService authService;
    private final AuditLogDao auditLogDao;
    private final Runnable onDataChanged;

    private final Map<VehicleType, JTextField[]> pricingFields = new EnumMap<>(VehicleType.class);
    private final DefaultTableModel userModel = Theme.readOnlyModel("ID", "Tên đăng nhập", "Họ tên", "Vai trò", "Trạng thái", "Ngày tạo");
    private final JTable userTable = new JTable(userModel);
    private List<UserAccount> users = List.of();

    private final DefaultTableModel logModel = Theme.readOnlyModel("ID", "Thời gian", "Tài khoản", "Hành động", "Chi tiết");
    private final JTable logTable = new JTable(logModel);

    public AdminSettingsPanel(ParkingService parkingService, AuthService authService,
                              AuditLogDao auditLogDao, Runnable onDataChanged) {
        this.parkingService = parkingService;
        this.authService = authService;
        this.auditLogDao = auditLogDao;
        this.onDataChanged = onDataChanged;

        setLayout(new BorderLayout(0, 14));
        setBackground(Theme.BG_APP);
        setBorder(new EmptyBorder(20, 24, 20, 24));

        JLabel title = new JLabel("Cấu hình & Quản trị hệ thống");
        title.setFont(Theme.FONT_TITLE);
        add(title, BorderLayout.NORTH);

        JTabbedPane innerTabs = new JTabbedPane();
        innerTabs.setFont(Theme.FONT_SUBTITLE);
        innerTabs.addTab("Bảng giá & Chính sách", buildPricingTab());
        innerTabs.addTab("Quản lý Tài khoản", buildUsersTab());
        innerTabs.addTab("Nhật ký hoạt động", buildAuditTab());
        add(innerTabs, BorderLayout.CENTER);
    }

    private JPanel buildPricingTab() {
        JPanel card = Theme.cardPanel();
        card.setLayout(new BorderLayout(0, 14));

        JPanel grid = new JPanel(new GridLayout(VehicleType.values().length + 1, 6, 12, 12));
        grid.setOpaque(false);
        String[] headers = {"Loại phương tiện", "Đơn giá / giờ (đ)", "Phút miễn phí đầu", "Phụ thu qua đêm (đ)", "Trần tối đa / ngày (đ)", "Giá vé tháng (đ)"};
        for (String h : headers) {
            JLabel lbl = new JLabel(h);
            lbl.setFont(Theme.FONT_BOLD);
            lbl.setForeground(Theme.TEXT_MUTED);
            grid.add(lbl);
        }

        for (VehicleType vt : VehicleType.values()) {
            JLabel typeLbl = new JLabel(vt.getLabel());
            typeLbl.setFont(Theme.FONT_SUBTITLE);
            grid.add(typeLbl);

            JTextField[] fields = new JTextField[5];
            for (int i = 0; i < 5; i++) {
                fields[i] = new JTextField();
                fields[i].setFont(Theme.FONT_BODY);
                grid.add(fields[i]);
            }
            pricingFields.put(vt, fields);
        }

        JPanel wrap = new JPanel(new BorderLayout());
        wrap.setOpaque(false);
        wrap.add(grid, BorderLayout.NORTH);
        JLabel note = new JLabel("<html><br><span style='color:#64748b'>Ghi chú: Nhập 0 cho Trần ngày nếu không giới hạn. Phụ thu qua đêm tính theo mỗi lần xe gửi qua 00:00 sang ngày mới.</span></html>");
        wrap.add(note, BorderLayout.CENTER);
        card.add(wrap, BorderLayout.CENTER);

        JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        footer.setOpaque(false);
        JButton reloadBtn = Theme.secondaryButton("Khôi phục từ CSDL");
        reloadBtn.addActionListener(e -> reloadAll());
        JButton saveBtn = Theme.button("Lưu cấu hình bảng giá", Theme.PRIMARY);
        saveBtn.addActionListener(e -> savePricing());
        footer.add(reloadBtn);
        footer.add(saveBtn);
        card.add(footer, BorderLayout.SOUTH);
        return card;
    }

    private JPanel buildUsersTab() {
        JPanel card = Theme.cardPanel();
        card.setLayout(new BorderLayout(0, 12));
        Theme.styleTable(userTable);
        card.add(new JScrollPane(userTable), BorderLayout.CENTER);

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        actions.setOpaque(false);
        JButton addBtn = Theme.button("+ Tạo tài khoản", Theme.PRIMARY);
        addBtn.addActionListener(e -> createUser());
        JButton resetPwBtn = Theme.secondaryButton("Đặt lại mật khẩu");
        resetPwBtn.addActionListener(e -> resetPassword());
        JButton toggleRoleBtn = Theme.secondaryButton("Đổi quyền (Admin/Staff)");
        toggleRoleBtn.addActionListener(e -> toggleRole());
        JButton toggleLockBtn = Theme.button("Khóa / Mở khóa", Theme.WARNING);
        toggleLockBtn.addActionListener(e -> toggleActive());

        actions.add(addBtn);
        actions.add(resetPwBtn);
        actions.add(toggleRoleBtn);
        actions.add(toggleLockBtn);
        card.add(actions, BorderLayout.SOUTH);
        return card;
    }

    private JPanel buildAuditTab() {
        JPanel card = Theme.cardPanel();
        card.setLayout(new BorderLayout(0, 10));
        Theme.styleTable(logTable);
        card.add(new JScrollPane(logTable), BorderLayout.CENTER);
        JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        footer.setOpaque(false);
        JButton refreshBtn = Theme.secondaryButton("Tải lại nhật ký");
        refreshBtn.addActionListener(e -> reloadAuditLogs());
        footer.add(refreshBtn);
        card.add(footer, BorderLayout.SOUTH);
        return card;
    }

    public void reloadAll() {
        try {
            authService.requireAdmin();
            Map<VehicleType, PricingRule> map = parkingService.getPricingRules();
            for (VehicleType vt : VehicleType.values()) {
                PricingRule r = map.get(vt);
                JTextField[] f = pricingFields.get(vt);
                if (r != null && f != null) {
                    f[0].setText(formatThousands(r.getHourlyRate()));
                    f[1].setText(String.valueOf(r.getFreeMinutes()));
                    f[2].setText(formatThousands(r.getOvernightSurcharge()));
                    f[3].setText(formatThousands(r.getDailyCap()));
                    f[4].setText(formatThousands(r.getMonthlyPrice()));
                }
            }

            refreshAccounts();
        } catch (Exception ex) {
            Theme.showError(this, ex.getMessage());
        }
    }

    /** Làm mới định kỳ không ghi đè bảng giá quản trị viên đang nhập. */
    public void refreshAccounts() {
        try {
            Integer selectedId = null;
            int selVr = userTable.getSelectedRow();
            if (selVr >= 0) {
                int selMr = userTable.convertRowIndexToModel(selVr);
                if (selMr >= 0 && selMr < users.size()) {
                    selectedId = users.get(selMr).getId();
                }
            }

            users = authService.listUsers();
            userModel.setRowCount(0);
            int rowToSelect = -1;
            for (int i = 0; i < users.size(); i++) {
                UserAccount u = users.get(i);
                if (selectedId != null && selectedId.equals(u.getId())) {
                    rowToSelect = i;
                }
                userModel.addRow(new Object[]{
                        u.getId(),
                        u.getUsername(),
                        u.getFullName(),
                        u.getRole().getLabel(),
                        u.isActive() ? "Đang hoạt động" : "Đã khóa",
                        FormatUtil.dateTime(u.getCreatedAt())
                });
            }
            if (rowToSelect >= 0) {
                int vr = userTable.convertRowIndexToView(rowToSelect);
                if (vr >= 0) {
                    userTable.setRowSelectionInterval(vr, vr);
                }
            }
            reloadAuditLogs();
        } catch (Exception ex) {
            Theme.showError(this, ex.getMessage());
        }
    }

    private void reloadAuditLogs() {
        try {
            authService.requireAdmin();
            List<AuditLog> logs = auditLogDao.findRecent(200);
            logModel.setRowCount(0);
            for (AuditLog log : logs) {
                logModel.addRow(new Object[]{
                        log.getId(),
                        FormatUtil.dateTime(log.getCreatedAt()),
                        log.getUsername(),
                        log.getAction(),
                        log.getDetails()
                });
            }
        } catch (Exception ex) {
            Theme.showError(this, ex.getMessage());
        }
    }

    private static String formatThousands(long value) {
        return String.format("%,d", value).replace(',', ' ');
    }

    private static long parseGroupedLong(String text) {
        String cleaned = text == null ? "" : text.replaceAll("[\\s.,]", "").trim();
        return Long.parseLong(cleaned);
    }

    private void savePricing() {
        try {
            authService.requireAdmin();
            List<PricingRule> rules = new ArrayList<>();
            for (VehicleType vt : VehicleType.values()) {
                JTextField[] f = pricingFields.get(vt);
                PricingRule rule = new PricingRule(
                        vt,
                        parseGroupedLong(f[0].getText()),
                        Integer.parseInt(f[1].getText().trim()),
                        parseGroupedLong(f[2].getText()),
                        parseGroupedLong(f[3].getText()),
                        parseGroupedLong(f[4].getText())
                );
                rules.add(rule);
            }
            parkingService.savePricingRules(rules, authService.getCurrentUsername());
            reloadAll();
            Theme.showInfo(this, "Đã lưu cấu hình bảng giá mới!");
            onDataChanged.run();
        } catch (NumberFormatException nfe) {
            Theme.showError(this, "Vui lòng chỉ nhập số nguyên hợp lệ vào các ô giá/phút.");
        } catch (Exception ex) {
            Theme.showError(this, ex.getMessage());
        }
    }

    private UserAccount selectedUser() {
        int vr = userTable.getSelectedRow();
        if (vr < 0) {
            Theme.showError(this, "Vui lòng chọn một tài khoản trong bảng.");
            return null;
        }
        return users.get(userTable.convertRowIndexToModel(vr));
    }

    private void createUser() {
        JTextField uF = new JTextField(16);
        JTextField nF = new JTextField(18);
        JPasswordField pF = new JPasswordField(16);
        JComboBox<UserRole> rC = new JComboBox<>(UserRole.values());
        JPanel p = new JPanel(new GridLayout(4, 2, 8, 8));
        p.add(new JLabel("Tên đăng nhập:")); p.add(uF);
        p.add(new JLabel("Họ và tên:")); p.add(nF);
        p.add(new JLabel("Mật khẩu:")); p.add(pF);
        p.add(new JLabel("Vai trò:")); p.add(rC);

        if (JOptionPane.showConfirmDialog(this, p, "Tạo tài khoản mới", JOptionPane.OK_CANCEL_OPTION) == JOptionPane.OK_OPTION) {
            try {
                authService.createUser(uF.getText(), new String(pF.getPassword()), nF.getText(), (UserRole) rC.getSelectedItem());
                Theme.showInfo(this, "Tạo tài khoản thành công!");
                reloadAll();
            } catch (Exception ex) {
                Theme.showError(this, ex.getMessage());
            }
        }
    }

    private void resetPassword() {
        UserAccount u = selectedUser();
        if (u == null) {
            return;
        }
        String newPw = JOptionPane.showInputDialog(this, "Nhập mật khẩu mới cho " + u.getUsername() + ":");
        if (newPw != null) {
            try {
                authService.resetPassword(u.getId(), u.getUsername(), newPw);
                Theme.showInfo(this, "Đã đặt lại mật khẩu cho " + u.getUsername() + ".");
                reloadAuditLogs();
            } catch (Exception ex) {
                Theme.showError(this, ex.getMessage());
            }
        }
    }

    private void toggleRole() {
        UserAccount u = selectedUser();
        if (u == null) {
            return;
        }
        UserRole next = u.getRole() == UserRole.ADMIN ? UserRole.STAFF : UserRole.ADMIN;
        try {
            authService.updateRoleAndStatus(u.getId(), u.getUsername(), next, u.isActive());
            if (!authService.isAdmin()) onDataChanged.run();
            else reloadAll();
        } catch (Exception ex) {
            Theme.showError(this, ex.getMessage());
        }
    }

    private void toggleActive() {
        UserAccount u = selectedUser();
        if (u == null) {
            return;
        }
        try {
            authService.updateRoleAndStatus(u.getId(), u.getUsername(), u.getRole(), !u.isActive());
            reloadAll();
        } catch (Exception ex) {
            Theme.showError(this, ex.getMessage());
        }
    }
}
