package vn.edu.parking.ui;

import vn.edu.parking.config.ConnectionFactory;
import vn.edu.parking.dao.AuditLogDao;
import vn.edu.parking.dao.MonthlyPassDao;
import vn.edu.parking.model.DashboardStats;
import vn.edu.parking.model.ParkingSession;
import vn.edu.parking.model.ParkingSpot;
import vn.edu.parking.model.PricingRule;
import vn.edu.parking.model.VehicleType;
import vn.edu.parking.model.UserRole;
import java.sql.SQLException;
import vn.edu.parking.service.AuthService;
import vn.edu.parking.service.ParkingService;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Cửa sổ chính của ứng dụng Smart Parking với thanh điều hướng bên trái và tải dữ liệu bất đồng bộ.
 */
public class MainFrame extends JFrame {
    private static final String CARD_DASHBOARD = "DASHBOARD";
    private static final String CARD_GATE = "GATE";
    private static final String CARD_MAP = "MAP";
    private static final String CARD_ACTIVE = "ACTIVE";
    private static final String CARD_PASSES = "PASSES";
    private static final String CARD_HISTORY = "HISTORY";
    private static final String CARD_ADMIN = "ADMIN";

    private final ConnectionFactory factory;
    private final AuthService authService;
    private final ParkingService parkingService;
    private final Runnable onLogoutCallback;
    private final UserRole loginRole;

    private final CardLayout cardLayout = new CardLayout();
    private final JPanel contentArea = new JPanel(cardLayout);
    private final Map<String, JButton> navButtons = new LinkedHashMap<>();

    private final JLabel clockLabel = new JLabel();
    private final JLabel quickAvailBadge = new JLabel("Sẵn sàng: —");
    private final JLabel overstayAlertBadge = new JLabel();
    private final Timer clockTimer;
    private final Timer autoRefreshTimer;

    private final DashboardPanel dashboardPanel;
    private final SmartGatePanel smartGatePanel;
    private final ParkingMapPanel parkingMapPanel;
    private final ActiveVehiclesPanel activeVehiclesPanel;
    private final MonthlyPassPanel monthlyPassPanel;
    private final HistoryAnalyticsPanel historyPanel;
    private final AdminSettingsPanel adminPanel;

    private String currentCard = CARD_DASHBOARD;
    private volatile boolean loading = false;

    public MainFrame(ConnectionFactory factory, AuthService authService, ParkingService parkingService,
                     MonthlyPassDao monthlyPassDao, AuditLogDao auditLogDao, Runnable onLogoutCallback) {
        super("Smart Parking | Phần mềm quản lý bãi đỗ xe thông minh"
                + (factory.isSqlServer() ? "" : " [Chế độ Demo Offline]"));
        this.factory = factory;
        this.authService = authService;
        this.parkingService = parkingService;
        this.onLogoutCallback = onLogoutCallback;
        this.loginRole = authService.getCurrentUser().getRole();

        setDefaultCloseOperation(EXIT_ON_CLOSE);
        setSize(1340, 820);
        setMinimumSize(new Dimension(1120, 680));
        setLocationRelativeTo(null);
        Theme.applyAppIcon(this);
        setLayout(new BorderLayout());

        dashboardPanel = new DashboardPanel(this::refreshAll);
        smartGatePanel = new SmartGatePanel(parkingService, authService, this::refreshAll);
        parkingMapPanel = new ParkingMapPanel(
                parkingService,
                authService,
                spot -> {
                    switchTo(CARD_GATE);
                    smartGatePanel.preselectSpotForCheckIn(spot);
                },
                plate -> {
                    switchTo(CARD_GATE);
                    smartGatePanel.loadSessionForCheckOut(plate);
                },
                this::refreshAll
        );
        activeVehiclesPanel = new ActiveVehiclesPanel(
                plate -> {
                    switchTo(CARD_GATE);
                    smartGatePanel.loadSessionForCheckOut(plate);
                },
                this::refreshAll
        );
        monthlyPassPanel = new MonthlyPassPanel(monthlyPassDao, parkingService, authService, this::refreshAll);
        historyPanel = new HistoryAnalyticsPanel(parkingService);
        adminPanel = new AdminSettingsPanel(parkingService, authService, auditLogDao, this::refreshAll);

        contentArea.add(dashboardPanel, CARD_DASHBOARD);
        contentArea.add(smartGatePanel, CARD_GATE);
        contentArea.add(parkingMapPanel, CARD_MAP);
        contentArea.add(activeVehiclesPanel, CARD_ACTIVE);
        contentArea.add(monthlyPassPanel, CARD_PASSES);
        contentArea.add(historyPanel, CARD_HISTORY);
        contentArea.add(adminPanel, CARD_ADMIN);

        add(buildSidebar(), BorderLayout.WEST);

        JPanel rightWrap = new JPanel(new BorderLayout());
        rightWrap.add(buildTopHeader(), BorderLayout.NORTH);
        rightWrap.add(contentArea, BorderLayout.CENTER);
        add(rightWrap, BorderLayout.CENTER);

        DateTimeFormatter clockFmt = DateTimeFormatter.ofPattern("HH:mm:ss  •  dd/MM/yyyy");
        clockLabel.setText(LocalDateTime.now().format(clockFmt));
        clockTimer = new Timer(1000, e -> clockLabel.setText(LocalDateTime.now().format(clockFmt)));
        clockTimer.start();

        autoRefreshTimer = new Timer(20_000, e -> refreshAll());
        autoRefreshTimer.start();

        switchTo(CARD_DASHBOARD);
        refreshAll();
    }

    private JPanel buildSidebar() {
        JPanel sidebar = new JPanel(new BorderLayout());
        sidebar.setBackground(Theme.BG_SIDEBAR);
        sidebar.setPreferredSize(new Dimension(245, 0));
        sidebar.setBorder(new EmptyBorder(20, 14, 18, 14));

        JPanel brand = new JPanel(new BorderLayout(0, 4));
        brand.setOpaque(false);
        brand.setBorder(new EmptyBorder(0, 8, 22, 8));
        JLabel appTitle = new JLabel("SMART PARKING");
        appTitle.setFont(new Font("Segoe UI", Font.BOLD, 19));
        appTitle.setForeground(Color.WHITE);
        JLabel appSub = new JLabel("Quản lý bãi xe thông minh");
        appSub.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        appSub.setForeground(new Color(148, 163, 184));
        brand.add(appTitle, BorderLayout.NORTH);
        brand.add(appSub, BorderLayout.SOUTH);
        sidebar.add(brand, BorderLayout.NORTH);

        JPanel menu = new JPanel();
        menu.setLayout(new BoxLayout(menu, BoxLayout.Y_AXIS));
        menu.setOpaque(false);

        addNavButton(menu, CARD_DASHBOARD, "Tổng quan & Biểu đồ");
        addNavButton(menu, CARD_GATE, "Cổng thông minh (Vào/Ra)");
        addNavButton(menu, CARD_MAP, "Sơ đồ bãi đỗ");
        addNavButton(menu, CARD_ACTIVE, "Xe đang gửi");
        addNavButton(menu, CARD_PASSES, "Vé tháng & Khách hàng");
        addNavButton(menu, CARD_HISTORY, "Lịch sử & Báo cáo");
        if (authService.isAdmin()) {
            addNavButton(menu, CARD_ADMIN, "Cấu hình & Quản trị");
        }
        sidebar.add(menu, BorderLayout.CENTER);

        JPanel bottomUser = new JPanel(new BorderLayout(0, 10));
        bottomUser.setOpaque(false);
        bottomUser.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, new Color(30, 41, 59)),
                new EmptyBorder(14, 6, 0, 6)
        ));

        String fullName = authService.getCurrentUser() != null ? authService.getCurrentUser().getFullName() : "";
        String roleText = authService.getCurrentUser() != null ? authService.getCurrentUser().getRole().getLabel() : "";
        JLabel userInfo = new JLabel("<html><b style='color:white'>" + fullName + "</b><br>"
                + "<span style='color:#94a3b8;font-size:11px'>" + roleText + "</span></html>");

        JPanel btns = new JPanel(new BorderLayout(0, 6));
        btns.setOpaque(false);
        JPanel topBtns = new JPanel(new GridLayout(1, 2, 6, 0));
        topBtns.setOpaque(false);
        JButton changePwBtn = Theme.button("Đổi MK", new Color(51, 65, 85));
        changePwBtn.setToolTipText("Đổi mật khẩu cá nhân");
        changePwBtn.addActionListener(e -> openChangePasswordDialog());
        JButton dbBtn = Theme.button("Cấu hình DB", new Color(51, 65, 85));
        dbBtn.setToolTipText("Cấu hình kết nối SQL Server");
        dbBtn.addActionListener(e -> {
            DbConfigDialog dlg = new DbConfigDialog(this, factory);
            dlg.setVisible(true);
            if (dlg.isSaved()) {
                // CSDL mới có tập tài khoản riêng; phải xác thực lại trước khi sử dụng.
                logout();
            }
        });
        topBtns.add(changePwBtn);
        topBtns.add(dbBtn);

        JButton logoutBtn = Theme.button("Đăng xuất", new Color(185, 28, 28));
        logoutBtn.addActionListener(e -> logout());
        btns.add(topBtns, BorderLayout.NORTH);
        btns.add(logoutBtn, BorderLayout.SOUTH);

        bottomUser.add(userInfo, BorderLayout.NORTH);
        bottomUser.add(btns, BorderLayout.SOUTH);
        sidebar.add(bottomUser, BorderLayout.SOUTH);
        return sidebar;
    }

    private void addNavButton(JPanel menu, String cardKey, String text) {
        JButton btn = new JButton(text);
        btn.setHorizontalAlignment(SwingConstants.LEFT);
        btn.setFont(new Font("Segoe UI", Font.BOLD, 13));
        btn.setForeground(new Color(203, 213, 225));
        btn.setBackground(Theme.BG_SIDEBAR);
        btn.setFocusPainted(false);
        btn.setBorderPainted(false);
        btn.setMaximumSize(new Dimension(230, 44));
        btn.setPreferredSize(new Dimension(215, 44));
        btn.setBorder(new EmptyBorder(10, 14, 10, 14));
        btn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        btn.addActionListener(e -> switchTo(cardKey));

        navButtons.put(cardKey, btn);
        menu.add(btn);
        menu.add(Box.createVerticalStrut(4));
    }

    private JPanel buildTopHeader() {
        JPanel bar = new JPanel(new BorderLayout());
        bar.setBackground(Color.WHITE);
        bar.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, Theme.BORDER),
                new EmptyBorder(12, 24, 12, 24)
        ));

        quickAvailBadge.setFont(Theme.FONT_BOLD);
        quickAvailBadge.setForeground(Theme.SUCCESS);
        quickAvailBadge.setOpaque(true);
        quickAvailBadge.setBackground(Theme.SUCCESS_SOFT);
        quickAvailBadge.setBorder(new EmptyBorder(5, 12, 5, 12));

        overstayAlertBadge.setFont(Theme.FONT_BOLD);
        overstayAlertBadge.setForeground(Theme.WARNING);
        overstayAlertBadge.setOpaque(true);
        overstayAlertBadge.setBackground(Theme.WARNING_SOFT);
        overstayAlertBadge.setBorder(new EmptyBorder(5, 12, 5, 12));
        overstayAlertBadge.setVisible(false);

        JPanel leftBadges = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        leftBadges.setOpaque(false);
        leftBadges.add(quickAvailBadge);
        leftBadges.add(overstayAlertBadge);

        clockLabel.setFont(Theme.FONT_BOLD);
        clockLabel.setForeground(Theme.TEXT_MUTED);

        bar.add(leftBadges, BorderLayout.WEST);
        bar.add(clockLabel, BorderLayout.EAST);
        return bar;
    }

    private void switchTo(String cardKey) {
        currentCard = cardKey;
        cardLayout.show(contentArea, cardKey);
        for (Map.Entry<String, JButton> entry : navButtons.entrySet()) {
            boolean active = entry.getKey().equals(cardKey);
            JButton b = entry.getValue();
            b.setBackground(active ? Theme.PRIMARY : Theme.BG_SIDEBAR);
            b.setForeground(active ? Color.WHITE : new Color(203, 213, 225));
        }
        if (CARD_HISTORY.equals(cardKey)) {
            historyPanel.reload();
        } else if (CARD_ADMIN.equals(cardKey) && authService.isAdmin()) {
            adminPanel.reloadAll();
        } else if (CARD_PASSES.equals(cardKey)) {
            monthlyPassPanel.reloadPasses();
        }
    }

    public void refreshAll() {
        if (loading) {
            return;
        }
        try {
            if (authService.refreshSession().getRole() != loginRole) {
                Theme.showInfo(this, "Quyền tài khoản đã thay đổi. Vui lòng đăng nhập lại.");
                logout();
                return;
            }
        } catch (IllegalStateException ex) {
            Theme.showInfo(this, ex.getMessage());
            logout();
            return;
        } catch (SQLException ex) {
            Theme.showError(this, "Không kiểm tra được phiên đăng nhập: " + ex.getMessage());
            return;
        }
        loading = true;

        record Snapshot(DashboardStats stats, List<ParkingSpot> spots,
                        List<ParkingSession> parked, Map<VehicleType, PricingRule> pricing) {
        }

        SwingWorker<Snapshot, Void> worker = new SwingWorker<>() {
            @Override
            protected Snapshot doInBackground() throws Exception {
                DashboardStats stats = parkingService.getDashboardStats();
                List<ParkingSpot> spots = parkingService.getAllSpots();
                List<ParkingSession> parked = parkingService.getActiveSessions(null, null);
                Map<VehicleType, PricingRule> pricing = parkingService.getPricingRules();
                return new Snapshot(stats, spots, parked, pricing);
            }

            @Override
            protected void done() {
                loading = false;
                if (!isDisplayable()) return;
                try {
                    Snapshot snap = get();
                    dashboardPanel.updateData(snap.stats, snap.pricing);
                    smartGatePanel.refreshData(snap.spots, snap.parked);
                    parkingMapPanel.updateSpots(snap.spots);
                    activeVehiclesPanel.updateData(snap.parked, snap.pricing);
                    monthlyPassPanel.updateSpots(snap.spots);

                    if (CARD_HISTORY.equals(currentCard)) {
                        historyPanel.reload();
                    }
                    if (CARD_ADMIN.equals(currentCard) && authService.isAdmin()) {
                        adminPanel.refreshAccounts();
                    }

                    quickAvailBadge.setText("Chỗ trống: " + snap.stats.getAvailableSpots() + " / " + snap.stats.getTotalSpots()
                            + "   •   Xe đang gửi: " + snap.stats.getParkedCount());

                    LocalDateTime now = LocalDateTime.now();
                    long overstay = snap.parked.stream()
                            .filter(s -> s.getCheckin() != null && Duration.between(s.getCheckin(), now).toHours() >= 24)
                            .count();
                    if (overstay > 0) {
                        overstayAlertBadge.setText("Cảnh báo: " + overstay + " xe gửi quá 24 giờ");
                        overstayAlertBadge.setVisible(true);
                    } else {
                        overstayAlertBadge.setVisible(false);
                    }
                } catch (Exception ex) {
                    Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                    Theme.showError(MainFrame.this, "Lỗi tải dữ liệu từ SQL Server: " + cause.getMessage());
                }
            }
        };
        worker.execute();
    }

    private void openChangePasswordDialog() {
        JPasswordField oldF = new JPasswordField(16);
        JPasswordField newF = new JPasswordField(16);
        JPasswordField confirmF = new JPasswordField(16);
        JPanel p = new JPanel(new GridLayout(3, 2, 8, 8));
        p.add(new JLabel("Mật khẩu hiện tại:"));
        p.add(oldF);
        p.add(new JLabel("Mật khẩu mới:"));
        p.add(newF);
        p.add(new JLabel("Nhập lại mật khẩu mới:"));
        p.add(confirmF);

        if (JOptionPane.showConfirmDialog(this, p, "Đổi mật khẩu cá nhân",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) == JOptionPane.OK_OPTION) {
            String newPw = new String(newF.getPassword());
            String confirmPw = new String(confirmF.getPassword());
            if (!newPw.equals(confirmPw)) {
                Theme.showError(this, "Mật khẩu nhập lại không khớp.");
                return;
            }
            try {
                authService.changeOwnPassword(new String(oldF.getPassword()), newPw);
                Theme.showInfo(this, "Đã đổi mật khẩu thành công!");
            } catch (Exception ex) {
                Theme.showError(this, ex.getMessage());
            }
        }
    }

    private void logout() {
        clockTimer.stop();
        autoRefreshTimer.stop();
        authService.logout();
        dispose();
        onLogoutCallback.run();
    }
}
