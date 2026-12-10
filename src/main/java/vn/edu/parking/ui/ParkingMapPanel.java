package vn.edu.parking.ui;

import vn.edu.parking.model.ParkingSpot;
import vn.edu.parking.model.SpotStatus;
import vn.edu.parking.model.VehicleType;
import vn.edu.parking.service.AuthService;
import vn.edu.parking.service.ParkingService;
import vn.edu.parking.util.FormatUtil;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Sơ đồ bãi đỗ xe trực quan dạng thẻ lưới theo từng khu vực, hỗ trợ tương tác nhanh tại từng ô đỗ.
 */
public class ParkingMapPanel extends JPanel {
    private final ParkingService parkingService;
    private final AuthService authService;
    private final Consumer<ParkingSpot> onQuickCheckInSpot;
    private final Consumer<String> onQuickCheckOutPlate;
    private final Runnable onDataChanged;

    private final JComboBox<String> zoneFilter = new JComboBox<>(new String[]{"Tất cả khu vực"});
    private final JComboBox<String> statusFilter = new JComboBox<>(new String[]{
            "Tất cả trạng thái", "Còn trống", "Đang sử dụng", "Đặt trước", "Bảo trì"
    });
    private final JPanel gridContainer = new JPanel();
    private List<ParkingSpot> allSpots = List.of();

    public ParkingMapPanel(ParkingService parkingService, AuthService authService,
                           Consumer<ParkingSpot> onQuickCheckInSpot,
                           Consumer<String> onQuickCheckOutPlate,
                           Runnable onDataChanged) {
        this.parkingService = parkingService;
        this.authService = authService;
        this.onQuickCheckInSpot = onQuickCheckInSpot;
        this.onQuickCheckOutPlate = onQuickCheckOutPlate;
        this.onDataChanged = onDataChanged;

        setLayout(new BorderLayout(0, 14));
        setBackground(Theme.BG_APP);
        setBorder(new EmptyBorder(20, 24, 20, 24));

        JPanel top = new JPanel(new BorderLayout(10, 10));
        top.setOpaque(false);
        JLabel title = new JLabel("Sơ đồ bãi đỗ xe thông minh (Interactive Map)");
        title.setFont(Theme.FONT_TITLE);
        top.add(title, BorderLayout.WEST);

        JPanel controls = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        controls.setOpaque(false);
        zoneFilter.addActionListener(e -> renderGrid());
        statusFilter.addActionListener(e -> renderGrid());
        controls.add(zoneFilter);
        controls.add(statusFilter);

        if (authService.isAdmin()) {
            JButton addSpotBtn = Theme.button("+ Thêm vị trí đỗ", Theme.PRIMARY);
            addSpotBtn.addActionListener(e -> openAddSpotDialog());
            controls.add(addSpotBtn);
        }
        top.add(controls, BorderLayout.EAST);

        // Chú thích màu sắc trạng thái
        JPanel legend = new JPanel(new FlowLayout(FlowLayout.LEFT, 16, 4));
        legend.setOpaque(false);
        legend.add(legendChip("Còn trống", Theme.SUCCESS));
        legend.add(legendChip("Đang sử dụng", Theme.DANGER));
        legend.add(legendChip("Đặt trước (Vé tháng)", Theme.WARNING));
        legend.add(legendChip("Đang bảo trì", new Color(100, 116, 139)));
        JLabel hint = new JLabel("  •  Nhấp chuột vào từng ô để Nhận xe / Trả xe / Đổi trạng thái");
        hint.setForeground(Theme.TEXT_MUTED);
        hint.setFont(Theme.FONT_BODY);
        legend.add(hint);

        JPanel northWrap = new JPanel(new BorderLayout(0, 6));
        northWrap.setOpaque(false);
        northWrap.add(top, BorderLayout.NORTH);
        northWrap.add(legend, BorderLayout.SOUTH);
        add(northWrap, BorderLayout.NORTH);

        gridContainer.setLayout(new BoxLayout(gridContainer, BoxLayout.Y_AXIS));
        gridContainer.setBackground(Theme.BG_APP);
        JPanel wrap = new JPanel(new BorderLayout());
        wrap.setBackground(Theme.BG_APP);
        wrap.add(gridContainer, BorderLayout.NORTH);

        JScrollPane scroll = new JScrollPane(wrap);
        scroll.setBorder(null);
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        scroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        add(scroll, BorderLayout.CENTER);
    }

    public void updateSpots(List<ParkingSpot> spots) {
        this.allSpots = spots != null ? spots : List.of();
        Object currentZone = zoneFilter.getSelectedItem();
        zoneFilter.removeAllItems();
        zoneFilter.addItem("Tất cả khu vực");
        allSpots.stream().map(ParkingSpot::getZone).distinct().forEach(zoneFilter::addItem);
        if (currentZone != null) {
            zoneFilter.setSelectedItem(currentZone);
        }
        renderGrid();
    }

    private void renderGrid() {
        gridContainer.removeAll();
        String zSel = (String) zoneFilter.getSelectedItem();
        String sSel = (String) statusFilter.getSelectedItem();

        Map<String, List<ParkingSpot>> grouped = new LinkedHashMap<>();
        for (ParkingSpot spot : allSpots) {
            if (zSel != null && !"Tất cả khu vực".equals(zSel) && !zSel.equals(spot.getZone())) {
                continue;
            }
            if (sSel != null && !"Tất cả trạng thái".equals(sSel) && !sSel.equals(spot.getStatus().getLabel())) {
                continue;
            }
            grouped.computeIfAbsent(spot.getZone(), k -> new ArrayList<>()).add(spot);
        }

        if (grouped.isEmpty()) {
            JLabel emptyLbl = new JLabel("Không có vị trí nào khớp bộ lọc hiện tại.");
            emptyLbl.setFont(Theme.FONT_SUBTITLE);
            emptyLbl.setForeground(Theme.TEXT_MUTED);
            emptyLbl.setBorder(new EmptyBorder(24, 8, 24, 8));
            gridContainer.add(emptyLbl);
        } else {
            for (Map.Entry<String, List<ParkingSpot>> entry : grouped.entrySet()) {
                JPanel section = Theme.cardPanel();
                section.setLayout(new BorderLayout(0, 10));
                section.setAlignmentX(Component.LEFT_ALIGNMENT);

                long availCount = entry.getValue().stream().filter(s -> s.getStatus() == SpotStatus.AVAILABLE).count();
                JPanel secHeader = new JPanel(new BorderLayout());
                secHeader.setOpaque(false);
                JLabel zTitle = new JLabel(entry.getKey());
                zTitle.setFont(Theme.FONT_SUBTITLE);
                zTitle.setForeground(Theme.TEXT_PRIMARY);
                JLabel zStats = new JLabel("Còn trống: " + availCount + " / " + entry.getValue().size() + " ô");
                zStats.setFont(Theme.FONT_BOLD);
                zStats.setForeground(availCount > 0 ? Theme.SUCCESS : Theme.DANGER);
                secHeader.add(zTitle, BorderLayout.WEST);
                secHeader.add(zStats, BorderLayout.EAST);

                JPanel cardsPane = new JPanel(new Theme.WrapLayout(FlowLayout.LEFT, 10, 10));
                cardsPane.setOpaque(false);
                for (ParkingSpot spot : entry.getValue()) {
                    cardsPane.add(createSpotCard(spot));
                }

                section.add(secHeader, BorderLayout.NORTH);
                section.add(cardsPane, BorderLayout.CENTER);
                gridContainer.add(section);
                gridContainer.add(Box.createVerticalStrut(14));
            }
        }
        gridContainer.revalidate();
        gridContainer.repaint();
    }

    private JPanel createSpotCard(ParkingSpot spot) {
        Color accent;
        Color bg;
        switch (spot.getStatus()) {
            case OCCUPIED -> {
                accent = Theme.DANGER;
                bg = Theme.DANGER_SOFT;
            }
            case RESERVED -> {
                accent = Theme.WARNING;
                bg = Theme.WARNING_SOFT;
            }
            case MAINTENANCE -> {
                accent = new Color(100, 116, 139);
                bg = new Color(241, 245, 249);
            }
            default -> {
                accent = Theme.SUCCESS;
                bg = Theme.SUCCESS_SOFT;
            }
        }

        JPanel card = new JPanel(new BorderLayout(0, 4));
        card.setBackground(bg);
        card.setPreferredSize(new Dimension(178, 114));
        card.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        card.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(4, 1, 1, 1, accent),
                new EmptyBorder(10, 12, 10, 12)
        ));

        JPanel topRow = new JPanel(new BorderLayout());
        topRow.setOpaque(false);
        JLabel codeLbl = new JLabel(spot.getCode());
        codeLbl.setFont(new Font("Segoe UI", Font.BOLD, 17));
        codeLbl.setForeground(Theme.TEXT_PRIMARY);
        JLabel typeLbl = new JLabel(spot.getVehicleType().getLabel());
        typeLbl.setFont(new Font("Segoe UI", Font.BOLD, 11));
        typeLbl.setForeground(Theme.TEXT_MUTED);
        topRow.add(codeLbl, BorderLayout.WEST);
        topRow.add(typeLbl, BorderLayout.EAST);

        String centerHtml;
        if (spot.getStatus() == SpotStatus.OCCUPIED && spot.getCurrentPlate() != null) {
            String dur = spot.getCurrentCheckin() != null
                    ? FormatUtil.duration(spot.getCurrentCheckin(), LocalDateTime.now())
                    : "";
            centerHtml = "<html><b style='color:#b91c1c;font-size:12px'>" + escHtml(spot.getCurrentPlate())
                    + "</b><br><span style='color:#64748b;font-size:10px'>Đã đỗ: " + escHtml(dur) + "</span></html>";
        } else if (spot.getStatus() == SpotStatus.RESERVED && spot.getReservedPlate() != null) {
            String owner = spot.getReservedOwnerName() != null ? spot.getReservedOwnerName() : "Khách vé tháng";
            String phone = (spot.getReservedPhone() != null && !spot.getReservedPhone().isBlank())
                    ? spot.getReservedPhone()
                    : "Chưa có SĐT";
            centerHtml = "<html><b style='color:#b45309;font-size:12px'>" + escHtml(spot.getReservedPlate())
                    + "</b><br><span style='color:#334155;font-size:10px'>" + escHtml(owner) + "</span>"
                    + "<br><span style='color:#64748b;font-size:10px'>SĐT: " + escHtml(phone) + "</span></html>";
            String hsd = spot.getReservedEndDate() != null ? FormatUtil.date(spot.getReservedEndDate()) : "-";
            card.setToolTipText("<html><b>Vé tháng đặt trước</b><br>Biển số: " + escHtml(spot.getReservedPlate())
                    + "<br>Chủ xe: " + escHtml(owner)
                    + "<br>SĐT: " + escHtml(phone)
                    + "<br>HSD: " + escHtml(hsd) + "</html>");
        } else {
            centerHtml = "<html><b>" + escHtml(spot.getStatus().getLabel()) + "</b><br>"
                    + "<span style='color:#64748b;font-size:10px'>" + escHtml(spot.getZone()) + "</span></html>";
        }
        JLabel midLbl = new JLabel(centerHtml);
        midLbl.setFont(new Font("Segoe UI", Font.PLAIN, 12));

        card.add(topRow, BorderLayout.NORTH);
        card.add(midLbl, BorderLayout.CENTER);

        card.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                handleSpotClick(spot);
            }
        });
        return card;
    }

    private void handleSpotClick(ParkingSpot spot) {
        if (spot.getStatus() == SpotStatus.OCCUPIED) {
            String[] opts = {"Làm thủ tục lấy xe", "Đóng"};
            int ch = JOptionPane.showOptionDialog(this,
                    "Ô đỗ " + spot.getCode() + " đang có xe biển số: " + spot.getCurrentPlate()
                            + "\nMã vé: " + spot.getCurrentTicketCode()
                            + "\nGiờ vào: " + FormatUtil.dateTime(spot.getCurrentCheckin()),
                    "Chi tiết vị trí " + spot.getCode(),
                    JOptionPane.DEFAULT_OPTION, JOptionPane.INFORMATION_MESSAGE, null, opts, opts[0]);
            if (ch == 0) {
                onQuickCheckOutPlate.accept(spot.getCurrentPlate());
            }
            return;
        }

        if (spot.getStatus() == SpotStatus.AVAILABLE || spot.getStatus() == SpotStatus.RESERVED) {
            String detail = buildSpotInfoText(spot);
            if (authService.isAdmin()) {
                String[] opts = {"Nhận xe vào ô này", "Sửa vị trí / loại xe", "Chuyển Bảo trì", "Xóa vị trí"};
                int ch = JOptionPane.showOptionDialog(this,
                        detail,
                        "Thao tác vị trí " + spot.getCode(),
                        JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, opts, opts[0]);
                if (ch == 0) {
                    onQuickCheckInSpot.accept(spot);
                } else if (ch == 1) {
                    openEditSpotDialog(spot);
                } else if (ch == 2) {
                    updateStatus(spot, SpotStatus.MAINTENANCE);
                } else if (ch == 3) {
                    deleteSpot(spot);
                }
            } else {
                int ch = JOptionPane.showConfirmDialog(this,
                        detail + "\n\nNhận xe nhanh vào vị trí " + spot.getCode() + "?",
                        "Chi tiết vị trí " + spot.getCode(), JOptionPane.YES_NO_OPTION);
                if (ch == JOptionPane.YES_OPTION) {
                    onQuickCheckInSpot.accept(spot);
                }
            }
            return;
        }

        if (spot.getStatus() == SpotStatus.MAINTENANCE) {
            if (authService.isAdmin()) {
                int ch = JOptionPane.showConfirmDialog(this,
                        "Ô " + spot.getCode() + " đang bảo trì. Mở lại trạng thái Còn trống?",
                        "Mở khóa vị trí", JOptionPane.YES_NO_OPTION);
                if (ch == JOptionPane.YES_OPTION) {
                    updateStatus(spot, SpotStatus.AVAILABLE);
                }
            } else {
                Theme.showInfo(this, "Vị trí " + spot.getCode() + " đang được bảo trì.");
            }
        }
    }

    private String buildSpotInfoText(ParkingSpot spot) {
        StringBuilder sb = new StringBuilder();
        sb.append("Vị trí: ").append(spot.getCode())
                .append(" (").append(spot.getZone()).append(" - ").append(spot.getVehicleType().getLabel()).append(")\n")
                .append("Trạng thái: ").append(spot.getStatus().getLabel());
        if (spot.getStatus() == SpotStatus.RESERVED && spot.getReservedPlate() != null) {
            sb.append("\n\nThông tin vé tháng đặt trước:")
                    .append("\n• Biển số: ").append(spot.getReservedPlate())
                    .append("\n• Chủ xe: ").append(spot.getReservedOwnerName() != null ? spot.getReservedOwnerName() : "-")
                    .append("\n• Số điện thoại: ").append((spot.getReservedPhone() != null && !spot.getReservedPhone().isBlank())
                            ? spot.getReservedPhone() : "Chưa có")
                    .append("\n• Hiệu lực đến: ").append(spot.getReservedEndDate() != null
                            ? FormatUtil.date(spot.getReservedEndDate()) : "-");
        }
        return sb.toString();
    }

    private static String escHtml(String text) {
        if (text == null) {
            return "";
        }
        return text.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;");
    }

    private void openEditSpotDialog(ParkingSpot spot) {
        JComboBox<VehicleType> typeCombo = new JComboBox<>(VehicleType.values());
        typeCombo.setSelectedItem(spot.getVehicleType());
        JTextField codeField = new JTextField(spot.getCode(), 12);
        typeCombo.addActionListener(e -> {
            VehicleType vt = (VehicleType) typeCombo.getSelectedItem();
            if (vt != null) {
                String cur = codeField.getText().trim().toUpperCase();
                if (cur.isEmpty() || cur.equals("M") || cur.equals("O")) {
                    codeField.setText(vt.getPrefix());
                } else if (cur.startsWith("M") || cur.startsWith("O")) {
                    codeField.setText(vt.getPrefix() + cur.substring(1));
                }
            }
        });

        JPanel p = new JPanel(new GridLayout(2, 2, 8, 8));
        p.add(new JLabel("Loại xe phù hợp:"));
        p.add(typeCombo);
        p.add(new JLabel("Mã vị trí:"));
        p.add(codeField);

        if (JOptionPane.showConfirmDialog(this, p, "Cập nhật vị trí " + spot.getCode(),
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) == JOptionPane.OK_OPTION) {
            try {
                VehicleType selectedType = (VehicleType) typeCombo.getSelectedItem();
                String zoneText = selectedType != null ? selectedType.getDefaultZone() : spot.getZone();
                parkingService.updateSpotDetails(
                        spot.getId(),
                        codeField.getText().trim().toUpperCase(),
                        zoneText,
                        selectedType,
                        authService.getCurrentUsername()
                );
                onDataChanged.run();
            } catch (Exception ex) {
                Theme.showError(this, ex.getMessage());
            }
        }
    }

    private void updateStatus(ParkingSpot spot, SpotStatus newStatus) {
        try {
            parkingService.changeSpotStatus(spot.getId(), spot.getCode(), newStatus, authService.getCurrentUsername());
            onDataChanged.run();
        } catch (Exception ex) {
            Theme.showError(this, ex.getMessage());
        }
    }

    private void deleteSpot(ParkingSpot spot) {
        int ok = JOptionPane.showConfirmDialog(this,
                "Bạn có chắc muốn xóa vị trí " + spot.getCode() + "?",
                "Xác nhận xóa", JOptionPane.YES_NO_OPTION);
        if (ok != JOptionPane.YES_OPTION) {
            return;
        }
        try {
            parkingService.deleteSpot(spot.getId(), spot.getCode(), authService.getCurrentUsername());
            onDataChanged.run();
        } catch (Exception ex) {
            Theme.showError(this, ex.getMessage());
        }
    }

    private void openAddSpotDialog() {
        JComboBox<VehicleType> typeCombo = new JComboBox<>(VehicleType.values());
        JTextField codeField = new JTextField(VehicleType.MOTORBIKE.getPrefix(), 12);
        typeCombo.addActionListener(e -> {
            VehicleType vt = (VehicleType) typeCombo.getSelectedItem();
            if (vt != null) {
                String cur = codeField.getText().trim().toUpperCase();
                if (cur.isEmpty() || cur.equals("M") || cur.equals("O")) {
                    codeField.setText(vt.getPrefix());
                } else if (cur.startsWith("M") || cur.startsWith("O")) {
                    codeField.setText(vt.getPrefix() + cur.substring(1));
                }
            }
        });

        JPanel p = new JPanel(new GridLayout(2, 2, 8, 8));
        p.add(new JLabel("Loại xe phù hợp:"));
        p.add(typeCombo);
        p.add(new JLabel("Mã vị trí (vd: M11, O06):"));
        p.add(codeField);

        int res = JOptionPane.showConfirmDialog(this, p, "Thêm vị trí đỗ mới",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (res == JOptionPane.OK_OPTION) {
            try {
                VehicleType selectedType = (VehicleType) typeCombo.getSelectedItem();
                String zoneText = selectedType != null ? selectedType.getDefaultZone() : VehicleType.MOTORBIKE.getDefaultZone();
                parkingService.createSpot(
                        codeField.getText(),
                        zoneText,
                        selectedType,
                        authService.getCurrentUsername()
                );
                onDataChanged.run();
            } catch (Exception ex) {
                Theme.showError(this, ex.getMessage());
            }
        }
    }

    private static JPanel legendChip(String label, Color color) {
        JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 0));
        p.setOpaque(false);
        JPanel dot = new JPanel();
        dot.setBackground(color);
        dot.setPreferredSize(new Dimension(12, 12));
        JLabel l = new JLabel(label);
        l.setFont(Theme.FONT_BOLD);
        l.setForeground(Theme.TEXT_PRIMARY);
        p.add(dot);
        p.add(l);
        return p;
    }
}
