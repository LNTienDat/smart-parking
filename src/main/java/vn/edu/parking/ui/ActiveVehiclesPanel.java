package vn.edu.parking.ui;

import vn.edu.parking.model.FeeBreakdown;
import vn.edu.parking.model.ParkingSession;
import vn.edu.parking.model.PricingRule;
import vn.edu.parking.model.VehicleType;
import vn.edu.parking.service.PricingService;
import vn.edu.parking.util.FormatUtil;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Danh sách xe đang gửi trong bãi kèm tìm kiếm, lọc và tạm tính cước phí thời gian thực.
 */
public class ActiveVehiclesPanel extends JPanel {
    private final PricingService pricingService = new PricingService();
    private final Consumer<String> onCheckOutPlate;

    private final JTextField searchField = new JTextField(18);
    private final JComboBox<String> typeFilter = new JComboBox<>(new String[]{"Tất cả loại xe", "Xe máy", "Ô tô"});
    private final DefaultTableModel model = Theme.readOnlyModel(
            "ID", "Mã vé", "Biển số", "Loại xe", "Vị trí", "Giờ vào", "Thời gian gửi", "Hình thức", "Phí tạm tính", "NV nhận"
    );
    private final JTable table = new JTable(model);
    private final JLabel summaryLabel = new JLabel("Đang tải...");
    private List<ParkingSession> allSessions = List.of();
    private List<ParkingSession> displayedSessions = new ArrayList<>();
    private Map<VehicleType, PricingRule> pricingRules = Map.of();

    public ActiveVehiclesPanel(Consumer<String> onCheckOutPlate, Runnable onRefresh) {
        this.onCheckOutPlate = onCheckOutPlate;

        setLayout(new BorderLayout(0, 14));
        setBackground(Theme.BG_APP);
        setBorder(new EmptyBorder(20, 24, 20, 24));

        JPanel top = new JPanel(new BorderLayout(10, 10));
        top.setOpaque(false);
        JLabel title = new JLabel("Danh sách xe đang gửi trong bãi");
        title.setFont(Theme.FONT_TITLE);
        top.add(title, BorderLayout.WEST);

        JPanel filterBar = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        filterBar.setOpaque(false);
        searchField.setToolTipText("Tìm theo biển số, mã vé hoặc vị trí...");
        searchField.addActionListener(e -> applyFilter());
        JButton searchBtn = Theme.secondaryButton("Tìm kiếm");
        searchBtn.addActionListener(e -> applyFilter());
        typeFilter.addActionListener(e -> applyFilter());
        JButton refreshBtn = Theme.secondaryButton("Làm mới");
        refreshBtn.addActionListener(e -> onRefresh.run());

        filterBar.add(new JLabel("Từ khóa:"));
        filterBar.add(searchField);
        filterBar.add(typeFilter);
        filterBar.add(searchBtn);
        filterBar.add(refreshBtn);
        top.add(filterBar, BorderLayout.EAST);
        add(top, BorderLayout.NORTH);

        table.getColumnModel().getColumn(0).setMaxWidth(55);
        table.getColumnModel().getColumn(4).setMaxWidth(75);

        Theme.styleTable(table);
        table.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && table.getSelectedRow() >= 0) {
                    checkoutSelected();
                }
            }
        });
        JPanel tableCard = Theme.cardPanel();
        tableCard.setLayout(new BorderLayout(0, 12));
        tableCard.add(new JScrollPane(table), BorderLayout.CENTER);

        JPanel bottomBar = new JPanel(new BorderLayout());
        bottomBar.setOpaque(false);
        summaryLabel.setFont(Theme.FONT_BOLD);
        summaryLabel.setForeground(Theme.TEXT_MUTED);
        bottomBar.add(summaryLabel, BorderLayout.WEST);

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        actions.setOpaque(false);
        JButton ticketBtn = Theme.secondaryButton("Xem vé QR");
        ticketBtn.addActionListener(e -> showSelectedTicket());
        JButton checkoutBtn = Theme.button("Chuyển sang Cổng ra & Thanh toán", Theme.SUCCESS);
        checkoutBtn.addActionListener(e -> checkoutSelected());
        actions.add(ticketBtn);
        actions.add(checkoutBtn);
        bottomBar.add(actions, BorderLayout.EAST);
        tableCard.add(bottomBar, BorderLayout.SOUTH);

        add(tableCard, BorderLayout.CENTER);
    }

    public void updateData(List<ParkingSession> sessions, Map<VehicleType, PricingRule> pricingRules) {
        this.allSessions = sessions != null ? sessions : List.of();
        this.pricingRules = pricingRules != null ? pricingRules : Map.of();
        applyFilter();
    }

    private void applyFilter() {
        Long selectedId = null;
        int selVr = table.getSelectedRow();
        if (selVr >= 0) {
            int selMr = table.convertRowIndexToModel(selVr);
            if (selMr >= 0 && selMr < displayedSessions.size()) {
                selectedId = displayedSessions.get(selMr).getId();
            }
        }

        String kw = searchField.getText().trim().toUpperCase();
        String typeSel = (String) typeFilter.getSelectedItem();

        model.setRowCount(0);
        displayedSessions = new ArrayList<>();
        LocalDateTime now = LocalDateTime.now();
        int overstayCount = 0;
        int rowToSelect = -1;

        for (ParkingSession s : allSessions) {
            if (typeSel != null && !"Tất cả loại xe".equals(typeSel) && !s.getVehicleType().getLabel().equals(typeSel)) {
                continue;
            }
            if (!kw.isEmpty()) {
                String ticket = s.getTicketCode() != null ? s.getTicketCode().toUpperCase() : "";
                String plate = s.getPlate().toUpperCase();
                String spot = s.getSpotCode().toUpperCase();
                if (!plate.contains(kw) && !ticket.contains(kw) && !spot.contains(kw)) {
                    continue;
                }
            }
            PricingRule rule = pricingRules.get(s.getVehicleType());
            String estFee = "—";
            if (rule != null && s.getCheckin() != null) {
                FeeBreakdown fb = pricingService.calculate(s.getCheckin(), now, rule, s.isMonthlyPass());
                estFee = FormatUtil.money(fb.finalFee());
            }
            boolean overstay = s.getCheckin() != null && Duration.between(s.getCheckin(), now).toHours() >= 24;
            if (overstay) {
                overstayCount++;
            }
            String durText = FormatUtil.duration(s.getCheckin(), now) + (overstay ? " [Quá 24h]" : "");
            displayedSessions.add(s);
            if (selectedId != null && selectedId.equals(s.getId())) {
                rowToSelect = displayedSessions.size() - 1;
            }
            model.addRow(new Object[]{
                    s.getId(),
                    s.getTicketCode() != null ? s.getTicketCode() : ("SP-" + s.getId()),
                    s.getPlate(),
                    s.getVehicleType().getLabel(),
                    s.getSpotCode(),
                    FormatUtil.dateTime(s.getCheckin()),
                    durText,
                    s.isMonthlyPass() ? "Vé tháng" : "Vé lượt",
                    estFee,
                    s.getOperatorIn() != null ? s.getOperatorIn() : "—"
            });
        }
        summaryLabel.setText("Hiển thị: " + displayedSessions.size() + " xe"
                + (overstayCount > 0 ? ("  •  Cảnh báo gửi quá 24h: " + overstayCount + " xe") : "  •  Nhấp đúp vào dòng để lấy xe nhanh"));
        summaryLabel.setForeground(overstayCount > 0 ? Theme.WARNING : Theme.TEXT_MUTED);
        if (rowToSelect >= 0) {
            int vr = table.convertRowIndexToView(rowToSelect);
            if (vr >= 0) {
                table.setRowSelectionInterval(vr, vr);
            }
        }
    }

    private ParkingSession getSelectedSession() {
        int vr = table.getSelectedRow();
        if (vr < 0) {
            Theme.showError(this, "Vui lòng chọn một xe trong danh sách trước.");
            return null;
        }
        int mr = table.convertRowIndexToModel(vr);
        return displayedSessions.get(mr);
    }

    private void showSelectedTicket() {
        ParkingSession s = getSelectedSession();
        if (s != null) {
            TicketReceiptDialog.showEntryTicket(SwingUtilities.getWindowAncestor(this), s);
        }
    }

    private void checkoutSelected() {
        ParkingSession s = getSelectedSession();
        if (s != null) {
            onCheckOutPlate.accept(s.getPlate());
        }
    }
}
