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
    private final JComboBox<String> typeFilter = new JComboBox<>(new String[]{"Tất cả loại xe", "Xe máy", "Ô tô", "Xe điện"});
    private final DefaultTableModel model = Theme.readOnlyModel(
            "ID", "Mã vé", "Biển số", "Loại xe", "Vị trí", "Giờ vào", "Thời gian gửi", "Hình thức", "Phí tạm tính", "NV nhận"
    );
    private final JTable table = new JTable(model);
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

        Theme.styleTable(table);
        JPanel tableCard = Theme.cardPanel();
        tableCard.setLayout(new BorderLayout(0, 12));
        tableCard.add(new JScrollPane(table), BorderLayout.CENTER);

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        actions.setOpaque(false);
        JButton ticketBtn = Theme.secondaryButton("Xem vé QR");
        ticketBtn.addActionListener(e -> showSelectedTicket());
        JButton checkoutBtn = Theme.button("Chuyển sang Cổng ra & Thanh toán", Theme.SUCCESS);
        checkoutBtn.addActionListener(e -> checkoutSelected());
        actions.add(ticketBtn);
        actions.add(checkoutBtn);
        tableCard.add(actions, BorderLayout.SOUTH);

        add(tableCard, BorderLayout.CENTER);
    }

    public void updateData(List<ParkingSession> sessions, Map<VehicleType, PricingRule> pricingRules) {
        this.allSessions = sessions != null ? sessions : List.of();
        this.pricingRules = pricingRules != null ? pricingRules : Map.of();
        applyFilter();
    }

    private void applyFilter() {
        String kw = searchField.getText().trim().toUpperCase();
        String typeSel = (String) typeFilter.getSelectedItem();

        model.setRowCount(0);
        displayedSessions = new ArrayList<>();
        LocalDateTime now = LocalDateTime.now();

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
            displayedSessions.add(s);
            model.addRow(new Object[]{
                    s.getId(),
                    s.getTicketCode() != null ? s.getTicketCode() : ("SP-" + s.getId()),
                    s.getPlate(),
                    s.getVehicleType().getLabel(),
                    s.getSpotCode(),
                    FormatUtil.dateTime(s.getCheckin()),
                    FormatUtil.duration(s.getCheckin(), now),
                    s.isMonthlyPass() ? "Vé tháng" : "Vé lượt",
                    estFee,
                    s.getOperatorIn() != null ? s.getOperatorIn() : "—"
            });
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
