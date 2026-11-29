package vn.edu.parking.ui;

import vn.edu.parking.model.ParkingSession;
import vn.edu.parking.model.VehicleType;
import vn.edu.parking.service.ParkingService;
import vn.edu.parking.util.CsvExportUtil;
import vn.edu.parking.util.FormatUtil;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.io.File;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * Lịch sử gửi xe, bộ lọc đa tiêu chí, thống kê tổng hợp động và xuất báo cáo CSV/Excel.
 */
public class HistoryAnalyticsPanel extends JPanel {
    private final ParkingService parkingService;

    private final JComboBox<String> rangePreset = new JComboBox<>(new String[]{"Hôm nay", "7 ngày gần nhất", "Tháng này", "Tất cả", "Tùy chọn ngày"});
    private final JTextField fromDateField = new JTextField(FormatUtil.date(LocalDate.now().withDayOfMonth(1)), 9);
    private final JTextField toDateField = new JTextField(FormatUtil.date(LocalDate.now()), 9);
    private final JPanel customDateWrap = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
    private final JComboBox<String> typeFilter = new JComboBox<>(new String[]{"Tất cả loại xe", "Xe máy", "Ô tô", "Xe điện"});
    private final JComboBox<String> statusFilter = new JComboBox<>(new String[]{"Tất cả trạng thái", "Đang gửi", "Đã lấy"});
    private final JTextField keywordField = new JTextField(14);
    private final DefaultTableModel model = Theme.readOnlyModel(
            "ID", "Mã vé", "Biển số", "Loại xe", "Vị trí", "Giờ vào", "Giờ ra", "Loại lượt", "TT", "Phí", "Trạng thái", "NV trực"
    );
    private final JTable table = new JTable(model);
    private final JLabel statsLabel = new JLabel("Đang tải dữ liệu thống kê...");
    private List<ParkingSession> currentRows = new ArrayList<>();

    public HistoryAnalyticsPanel(ParkingService parkingService) {
        this.parkingService = parkingService;

        setLayout(new BorderLayout(0, 14));
        setBackground(Theme.BG_APP);
        setBorder(new EmptyBorder(20, 24, 20, 24));

        JPanel top = new JPanel(new BorderLayout(10, 10));
        top.setOpaque(false);
        JLabel title = new JLabel("Lịch sử lượt gửi & Báo cáo doanh thu");
        title.setFont(Theme.FONT_TITLE);
        top.add(title, BorderLayout.NORTH);

        JPanel filters = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
        filters.setOpaque(false);
        rangePreset.setSelectedIndex(2); // Mặc định "Tháng này"
        customDateWrap.setOpaque(false);
        customDateWrap.add(new JLabel("Từ:"));
        customDateWrap.add(fromDateField);
        customDateWrap.add(new JLabel("Đến:"));
        customDateWrap.add(toDateField);
        customDateWrap.setVisible(false);

        rangePreset.addActionListener(e -> {
            boolean custom = "Tùy chọn ngày".equals(rangePreset.getSelectedItem());
            customDateWrap.setVisible(custom);
            filters.revalidate();
            if (!custom) {
                reload();
            }
        });
        typeFilter.addActionListener(e -> reload());
        statusFilter.addActionListener(e -> reload());
        keywordField.addActionListener(e -> reload());
        JButton filterBtn = Theme.button("Lọc dữ liệu", Theme.PRIMARY);
        filterBtn.addActionListener(e -> reload());
        JButton exportBtn = Theme.button("Xuất báo cáo CSV (Excel)", Theme.SUCCESS);
        exportBtn.addActionListener(e -> exportCsv());

        filters.add(new JLabel("Thời gian:"));
        filters.add(rangePreset);
        filters.add(customDateWrap);
        filters.add(new JLabel("Loại xe:"));
        filters.add(typeFilter);
        filters.add(new JLabel("Trạng thái:"));
        filters.add(statusFilter);
        filters.add(new JLabel("Tìm:"));
        filters.add(keywordField);
        filters.add(filterBtn);
        filters.add(exportBtn);
        top.add(filters, BorderLayout.CENTER);
        JLabel dateBasis = new JLabel("Đã lấy: lọc theo ngày trả xe / thu tiền. Đang gửi: lọc theo ngày vào bãi.");
        dateBasis.setForeground(Theme.TEXT_MUTED);
        top.add(dateBasis, BorderLayout.SOUTH);
        add(top, BorderLayout.NORTH);

        Theme.styleTable(table);
        JPanel card = Theme.cardPanel();
        card.setLayout(new BorderLayout(0, 12));
        card.add(new JScrollPane(table), BorderLayout.CENTER);

        JPanel bottom = new JPanel(new BorderLayout());
        bottom.setOpaque(false);
        statsLabel.setFont(Theme.FONT_SUBTITLE);
        statsLabel.setForeground(Theme.PRIMARY);
        JButton viewReceiptBtn = Theme.secondaryButton("Xem lại Vé / Biên lai QR");
        viewReceiptBtn.addActionListener(e -> viewSelectedReceipt());
        bottom.add(statsLabel, BorderLayout.WEST);
        bottom.add(viewReceiptBtn, BorderLayout.EAST);
        card.add(bottom, BorderLayout.SOUTH);

        add(card, BorderLayout.CENTER);
    }

    public void reload() {
        try {
            LocalDate today = LocalDate.now();
            LocalDate from;
            LocalDate to;
            String preset = (String) rangePreset.getSelectedItem();
            if ("Tùy chọn ngày".equals(preset)) {
                from = FormatUtil.parseDate(fromDateField.getText());
                to = FormatUtil.parseDate(toDateField.getText());
                if (from != null && to != null && to.isBefore(from)) {
                    throw new IllegalArgumentException("Ngày kết thúc không được nhỏ hơn ngày bắt đầu.");
                }
            } else {
                from = switch (preset) {
                    case "Hôm nay" -> today;
                    case "7 ngày gần nhất" -> today.minusDays(6);
                    case "Tháng này" -> today.withDayOfMonth(1);
                    default -> null;
                };
                to = from != null ? today : null;
            }

            String typeStr = (String) typeFilter.getSelectedItem();
            VehicleType vt = (typeStr != null && !"Tất cả loại xe".equals(typeStr))
                    ? VehicleType.fromLabel(typeStr) : null;

            String stStr = (String) statusFilter.getSelectedItem();
            String stCode = "Đang gửi".equals(stStr) ? "PARKED"
                    : ("Đã lấy".equals(stStr) ? "COMPLETED" : "ALL");

            currentRows = parkingService.searchHistory(from, to, vt, stCode, keywordField.getText());
            long passRevenue = "PARKED".equals(stCode)
                    ? 0L
                    : parkingService.getMonthlyPassPaymentRevenue(from, to, vt, keywordField.getText());
            model.setRowCount(0);

            int parkedCnt = 0;
            int completedCnt = 0;
            long totalRevenue = 0;
            long cashRevenue = 0;
            long qrRevenue = 0;

            for (ParkingSession s : currentRows) {
                if (s.isParked()) {
                    parkedCnt++;
                } else {
                    completedCnt++;
                    totalRevenue += s.getFee();
                    if ("Chuyển khoản QR".equalsIgnoreCase(s.getPaymentMethod())) {
                        qrRevenue += s.getFee();
                    } else {
                        cashRevenue += s.getFee();
                    }
                }
                String ops = (s.getOperatorIn() != null ? s.getOperatorIn() : "—")
                        + (s.getOperatorOut() != null ? (" / " + s.getOperatorOut()) : "");
                model.addRow(new Object[]{
                        s.getId(),
                        s.getTicketCode() != null ? s.getTicketCode() : ("SP-" + s.getId()),
                        s.getPlate(),
                        s.getVehicleType().getLabel(),
                        s.getSpotCode(),
                        FormatUtil.dateTime(s.getCheckin()),
                        FormatUtil.dateTime(s.getCheckout()),
                        s.isMonthlyPass() ? "Vé tháng" : "Vé lượt",
                        s.getPaymentMethod() != null ? s.getPaymentMethod() : "—",
                        s.isParked() ? "—" : FormatUtil.money(s.getFee()),
                        s.isParked() ? "Đang gửi" : "Đã lấy",
                        ops
                });
            }

            statsLabel.setText(String.format(
                    "Lượt: %d (Đang gửi: %d, Đã lấy: %d)  |  Tiền mặt: %s  |  QR: %s  |  Vé tháng: %s  |  Tổng: %s",
                    currentRows.size(), parkedCnt, completedCnt,
                    FormatUtil.money(cashRevenue), FormatUtil.money(qrRevenue), FormatUtil.money(passRevenue),
                    FormatUtil.money(totalRevenue + passRevenue)
            ));
        } catch (Exception ex) {
            Theme.showError(this, ex.getMessage());
        }
    }

    private void viewSelectedReceipt() {
        int vr = table.getSelectedRow();
        if (vr < 0) {
            Theme.showError(this, "Vui lòng chọn một lượt gửi trong bảng.");
            return;
        }
        ParkingSession s = currentRows.get(table.convertRowIndexToModel(vr));
        if (s.isParked()) {
            TicketReceiptDialog.showEntryTicket(SwingUtilities.getWindowAncestor(this), s);
        } else {
            TicketReceiptDialog.showExitReceipt(SwingUtilities.getWindowAncestor(this), s, null);
        }
    }

    private void exportCsv() {
        if (currentRows.isEmpty()) {
            Theme.showError(this, "Không có dữ liệu trong bộ lọc hiện tại để xuất.");
            return;
        }
        JFileChooser fc = new JFileChooser();
        fc.setSelectedFile(new File("BaoCao_SmartParking_" + LocalDate.now() + ".csv"));
        if (fc.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
            try {
                File f = fc.getSelectedFile();
                if (!f.getName().toLowerCase().endsWith(".csv")) {
                    f = new File(f.getAbsolutePath() + ".csv");
                }
                CsvExportUtil.exportSessions(currentRows, f);
                Theme.showInfo(this, "Đã xuất báo cáo CSV thành công tại:\n" + f.getAbsolutePath());
            } catch (Exception ex) {
                Theme.showError(this, "Không thể xuất file: " + ex.getMessage());
            }
        }
    }
}
