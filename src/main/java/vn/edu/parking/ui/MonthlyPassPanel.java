package vn.edu.parking.ui;

import vn.edu.parking.dao.MonthlyPassDao;
import vn.edu.parking.model.MonthlyPass;
import vn.edu.parking.model.ParkingSpot;
import vn.edu.parking.model.SpotStatus;
import vn.edu.parking.model.VehicleType;
import vn.edu.parking.service.AuthService;
import vn.edu.parking.service.ParkingService;
import vn.edu.parking.util.Amounts;
import vn.edu.parking.util.FormatUtil;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

/**
 * Quản lý đăng ký, gia hạn và khóa/mở khóa vé tháng cho khách hàng cố định.
 */
public class MonthlyPassPanel extends JPanel {
    private final MonthlyPassDao monthlyPassDao;
    private final ParkingService parkingService;
    private final AuthService authService;
    private final Runnable onDataChanged;

    private final JTextField searchField = new JTextField(18);
    private final DefaultTableModel model = Theme.readOnlyModel(
            "ID", "Biển số", "Loại xe", "Chủ xe", "SĐT", "Từ ngày", "Đến ngày", "Ô cố định", "Đã thu", "Trạng thái"
    );
    private final JTable table = new JTable(model);
    private List<MonthlyPass> passes = new ArrayList<>();
    private List<ParkingSpot> availableSpots = List.of();

    public MonthlyPassPanel(MonthlyPassDao monthlyPassDao, ParkingService parkingService,
                            AuthService authService, Runnable onDataChanged) {
        this.monthlyPassDao = monthlyPassDao;
        this.parkingService = parkingService;
        this.authService = authService;
        this.onDataChanged = onDataChanged;

        setLayout(new BorderLayout(0, 14));
        setBackground(Theme.BG_APP);
        setBorder(new EmptyBorder(20, 24, 20, 24));

        JPanel top = new JPanel(new BorderLayout(10, 10));
        top.setOpaque(false);
        JLabel title = new JLabel("Quản lý Vé tháng & Khách hàng cố định");
        title.setFont(Theme.FONT_TITLE);
        top.add(title, BorderLayout.WEST);

        JPanel bar = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        bar.setOpaque(false);
        searchField.addActionListener(e -> reloadPasses());
        JButton searchBtn = Theme.secondaryButton("Tìm kiếm");
        searchBtn.addActionListener(e -> reloadPasses());
        JButton addBtn = Theme.button("+ Đăng ký vé tháng", Theme.PRIMARY);
        addBtn.addActionListener(e -> openRegisterDialog());

        bar.add(new JLabel("Biển số / Tên / SĐT:"));
        bar.add(searchField);
        bar.add(searchBtn);
        bar.add(addBtn);
        top.add(bar, BorderLayout.EAST);
        add(top, BorderLayout.NORTH);

        Theme.styleTable(table);
        JPanel card = Theme.cardPanel();
        card.setLayout(new BorderLayout(0, 12));
        card.add(new JScrollPane(table), BorderLayout.CENTER);

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        actions.setOpaque(false);
        JButton renewBtn = Theme.button("Gia hạn vé", Theme.SUCCESS);
        renewBtn.addActionListener(e -> renewSelected());
        JButton toggleBtn = Theme.secondaryButton("Khóa / Mở khóa vé");
        toggleBtn.addActionListener(e -> toggleSelected());
        actions.add(renewBtn);
        actions.add(toggleBtn);
        card.add(actions, BorderLayout.SOUTH);

        add(card, BorderLayout.CENTER);
    }

    public void updateSpots(List<ParkingSpot> spots) {
        this.availableSpots = spots != null ? spots : List.of();
        reloadPasses();
    }

    public void reloadPasses() {
        try {
            Integer selectedId = null;
            int selVr = table.getSelectedRow();
            if (selVr >= 0) {
                int selMr = table.convertRowIndexToModel(selVr);
                if (selMr >= 0 && selMr < passes.size()) {
                    selectedId = passes.get(selMr).getId();
                }
            }

            passes = monthlyPassDao.findAll(searchField.getText());
            model.setRowCount(0);
            LocalDate today = LocalDate.now();
            int rowToSelect = -1;
            for (int i = 0; i < passes.size(); i++) {
                MonthlyPass p = passes.get(i);
                if (selectedId != null && selectedId.equals(p.getId())) {
                    rowToSelect = i;
                }
                String status;
                if (!p.isActive()) {
                    status = "Đã khóa";
                } else if (p.getEndDate().isBefore(today)) {
                    status = "Hết hạn";
                } else if (p.getStartDate().isAfter(today)) {
                    status = "Chưa hiệu lực";
                } else {
                    long daysLeft = ChronoUnit.DAYS.between(today, p.getEndDate());
                    status = daysLeft <= 5 ? ("Sắp hết hạn (" + daysLeft + " ngày)") : ("Còn hạn (" + daysLeft + " ngày)");
                }
                model.addRow(new Object[]{
                        p.getId(),
                        p.getPlate(),
                        p.getVehicleType().getLabel(),
                        p.getOwnerName(),
                        p.getPhone() != null && !p.getPhone().isBlank() ? p.getPhone() : "—",
                        FormatUtil.date(p.getStartDate()),
                        FormatUtil.date(p.getEndDate()),
                        p.getAssignedSpotCode() != null ? p.getAssignedSpotCode() : "Linh hoạt",
                        FormatUtil.money(p.getFeePaid()),
                        status
                });
            }
            if (rowToSelect >= 0) {
                int vr = table.convertRowIndexToView(rowToSelect);
                if (vr >= 0) {
                    table.setRowSelectionInterval(vr, vr);
                }
            }
        } catch (Exception ex) {
            Theme.showError(this, ex.getMessage());
        }
    }

    private MonthlyPass selectedPass() {
        int vr = table.getSelectedRow();
        if (vr < 0) {
            Theme.showError(this, "Vui lòng chọn một vé tháng trong bảng trước.");
            return null;
        }
        return passes.get(table.convertRowIndexToModel(vr));
    }

    private void openRegisterDialog() {
        JTextField plateF = new JTextField(14);
        JComboBox<VehicleType> typeC = new JComboBox<>(VehicleType.values());
        JTextField ownerF = new JTextField(18);
        JTextField phoneF = new JTextField(14);
        JSpinner monthsSpin = new JSpinner(new SpinnerNumberModel(1, 1, 24, 1));
        JComboBox<SpotChoice> spotC = new JComboBox<>();
        JLabel pricePreview = new JLabel("—");
        pricePreview.setFont(Theme.FONT_SUBTITLE);
        pricePreview.setForeground(Theme.PRIMARY);

        Runnable updatePrice = () -> {
            try {
                VehicleType vt = (VehicleType) typeC.getSelectedItem();
                var rule = parkingService.getPricingRules().get(vt);
                int m = (int) monthsSpin.getValue();
                if (rule != null) {
                    pricePreview.setText(FormatUtil.money(Amounts.multiply(rule.getMonthlyPrice(), m)));
                }
            } catch (Exception ex) {
                pricePreview.setText("Vượt giới hạn");
            }
        };

        Runnable refillSpots = () -> {
            VehicleType vt = (VehicleType) typeC.getSelectedItem();
            spotC.removeAllItems();
            spotC.addItem(new SpotChoice(null, "Không gán cố định (Tự động chọn khi vào)"));
            for (ParkingSpot s : availableSpots) {
                if (s.getVehicleType() == vt && !s.isOccupied() && s.getStatus() == SpotStatus.AVAILABLE) {
                    spotC.addItem(new SpotChoice(s.getId(), s.getCode() + " (" + s.getZone() + ")"));
                }
            }
            updatePrice.run();
        };
        typeC.addActionListener(e -> refillSpots.run());
        monthsSpin.addChangeListener(e -> updatePrice.run());
        refillSpots.run();

        JPanel p = new JPanel(new GridLayout(7, 2, 8, 8));
        p.add(new JLabel("Biển số xe:")); p.add(plateF);
        p.add(new JLabel("Loại xe:")); p.add(typeC);
        p.add(new JLabel("Họ tên chủ xe:")); p.add(ownerF);
        p.add(new JLabel("Số điện thoại:")); p.add(phoneF);
        p.add(new JLabel("Số tháng đăng ký:")); p.add(monthsSpin);
        p.add(new JLabel("Gán ô đỗ cố định:")); p.add(spotC);
        p.add(new JLabel("Thành tiền dự kiến:")); p.add(pricePreview);

        int res = JOptionPane.showConfirmDialog(this, p, "Đăng ký vé tháng mới",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (res == JOptionPane.OK_OPTION) {
            try {
                SpotChoice sc = (SpotChoice) spotC.getSelectedItem();
                Integer spotId = sc != null ? sc.spotId : null;
                parkingService.registerMonthlyPass(
                        plateF.getText(),
                        (VehicleType) typeC.getSelectedItem(),
                        ownerF.getText(),
                        phoneF.getText(),
                        LocalDate.now(),
                        (int) monthsSpin.getValue(),
                        spotId,
                        authService.getCurrentUsername()
                );
                Theme.showInfo(this, "Đăng ký vé tháng thành công!");
                onDataChanged.run();
            } catch (Exception ex) {
                Theme.showError(this, ex.getMessage());
            }
        }
    }

    private void renewSelected() {
        MonthlyPass pass = selectedPass();
        if (pass == null) {
            return;
        }
        JSpinner monthsSpin = new JSpinner(new SpinnerNumberModel(1, 1, 24, 1));
        JLabel pricePreview = new JLabel("—");
        pricePreview.setFont(Theme.FONT_SUBTITLE);
        pricePreview.setForeground(Theme.PRIMARY);
        Runnable updateRenewPrice = () -> {
            try {
                var rule = parkingService.getPricingRules().get(pass.getVehicleType());
                if (rule != null) {
                    pricePreview.setText(FormatUtil.money(Amounts.multiply(rule.getMonthlyPrice(), (int) monthsSpin.getValue())));
                }
            } catch (Exception ex) {
                pricePreview.setText("Vượt giới hạn");
            }
        };
        monthsSpin.addChangeListener(e -> updateRenewPrice.run());
        updateRenewPrice.run();

        JPanel p = new JPanel(new GridLayout(3, 2, 8, 8));
        p.add(new JLabel("Biển số:"));
        p.add(new JLabel(pass.getPlate() + " (" + pass.getOwnerName() + ")"));
        p.add(new JLabel("Gia hạn thêm (tháng):"));
        p.add(monthsSpin);
        p.add(new JLabel("Phí gia hạn dự kiến:"));
        p.add(pricePreview);

        if (JOptionPane.showConfirmDialog(this, p, "Gia hạn vé tháng", JOptionPane.OK_CANCEL_OPTION) == JOptionPane.OK_OPTION) {
            try {
                parkingService.renewMonthlyPass(pass, (int) monthsSpin.getValue(), authService.getCurrentUsername());
                Theme.showInfo(this, "Đã gia hạn vé tháng cho xe " + pass.getPlate() + ".");
                onDataChanged.run();
            } catch (Exception ex) {
                Theme.showError(this, ex.getMessage());
            }
        }
    }

    private void toggleSelected() {
        MonthlyPass pass = selectedPass();
        if (pass == null) {
            return;
        }
        boolean next = !pass.isActive();
        try {
            parkingService.toggleMonthlyPassActive(pass, next, authService.getCurrentUsername());
            Theme.showInfo(this, (next ? "Đã mở khóa" : "Đã khóa") + " vé tháng của xe " + pass.getPlate() + ".");
            onDataChanged.run();
        } catch (Exception ex) {
            Theme.showError(this, ex.getMessage());
        }
    }

    private record SpotChoice(Integer spotId, String label) {
        @Override public String toString() { return label; }
    }
}
