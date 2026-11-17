package vn.edu.parking.ui;

import vn.edu.parking.model.FeeBreakdown;
import vn.edu.parking.model.ParkingSession;
import vn.edu.parking.util.FormatUtil;
import vn.edu.parking.util.QrCodeUtil;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;

/**
 * Hộp thoại hiển thị Vé gửi xe thông minh (có mã QR) hoặc Biên lai thanh toán khi xe ra.
 */
public class TicketReceiptDialog extends JDialog {
    private final BufferedImage qrImage;
    private final String defaultFileName;

    private TicketReceiptDialog(Window owner, String title, String headerBanner, Color bannerColor,
                                String qrContent, String defaultFileName, String[][] rows, String highlightTotal) {
        super(owner, title, ModalityType.APPLICATION_MODAL);
        this.qrImage = QrCodeUtil.createQrImage(qrContent, 190);
        this.defaultFileName = defaultFileName;

        setSize(480, 560);
        setLocationRelativeTo(owner);
        setLayout(new BorderLayout());
        getContentPane().setBackground(Color.WHITE);

        JPanel top = new JPanel(new BorderLayout());
        top.setBackground(bannerColor);
        top.setBorder(new EmptyBorder(16, 20, 16, 20));
        JLabel hLbl = new JLabel(headerBanner, SwingConstants.CENTER);
        hLbl.setFont(new Font("Segoe UI", Font.BOLD, 17));
        hLbl.setForeground(Color.WHITE);
        top.add(hLbl, BorderLayout.CENTER);
        add(top, BorderLayout.NORTH);

        JPanel body = new JPanel();
        body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));
        body.setBackground(Color.WHITE);
        body.setBorder(new EmptyBorder(18, 24, 14, 24));

        JLabel qrLabel = new JLabel(new ImageIcon(qrImage));
        qrLabel.setAlignmentX(Component.CENTER_ALIGNMENT);
        qrLabel.setBorder(BorderFactory.createLineBorder(Theme.BORDER, 1, true));
        body.add(qrLabel);
        body.add(Box.createVerticalStrut(14));

        JPanel infoGrid = new JPanel(new GridLayout(rows.length, 2, 10, 8));
        infoGrid.setBackground(Color.WHITE);
        infoGrid.setMaximumSize(new Dimension(420, rows.length * 28));
        for (String[] row : rows) {
            JLabel k = new JLabel(row[0]);
            k.setFont(Theme.FONT_BODY);
            k.setForeground(Theme.TEXT_MUTED);
            JLabel v = new JLabel(row[1]);
            v.setFont(Theme.FONT_BOLD);
            v.setForeground(Theme.TEXT_PRIMARY);
            v.setHorizontalAlignment(SwingConstants.RIGHT);
            infoGrid.add(k);
            infoGrid.add(v);
        }
        body.add(infoGrid);

        if (highlightTotal != null) {
            body.add(Box.createVerticalStrut(14));
            JPanel totalBox = new JPanel(new BorderLayout());
            totalBox.setBackground(Theme.PRIMARY_SOFT);
            totalBox.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(Theme.PRIMARY, 1, true),
                    new EmptyBorder(10, 14, 10, 14)
            ));
            totalBox.setMaximumSize(new Dimension(420, 48));
            JLabel lbl = new JLabel(highlightTotal, SwingConstants.CENTER);
            lbl.setFont(new Font("Segoe UI", Font.BOLD, 16));
            lbl.setForeground(Theme.PRIMARY);
            totalBox.add(lbl);
            body.add(totalBox);
        }
        add(body, BorderLayout.CENTER);

        JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 12));
        footer.setBackground(Theme.MUTED_BG);
        JButton saveBtn = Theme.secondaryButton("Lưu ảnh QR (PNG)");
        saveBtn.addActionListener(e -> saveQr());
        JButton closeBtn = Theme.button("Đóng", Theme.PRIMARY);
        closeBtn.addActionListener(e -> dispose());
        footer.add(saveBtn);
        footer.add(closeBtn);
        add(footer, BorderLayout.SOUTH);
    }

    public static void showEntryTicket(Window owner, ParkingSession session) {
        String ticket = session.getTicketCode() != null ? session.getTicketCode() : ("SP-" + session.getId());
        String qrPayload = "SMARTPARKING|TICKET=" + ticket
                + "|PLATE=" + session.getPlate()
                + "|SPOT=" + session.getSpotCode()
                + "|IN=" + FormatUtil.dateTime(session.getCheckin());
        String[][] rows = {
                {"Mã vé:", ticket},
                {"Biển số xe:", session.getPlate()},
                {"Loại phương tiện:", session.getVehicleType().getLabel()},
                {"Vị trí đỗ:", session.getSpotCode() + " (" + session.getZone() + ")"},
                {"Giờ vào bãi:", FormatUtil.dateTime(session.getCheckin())},
                {"Hình thức vé:", session.isMonthlyPass() ? "Vé tháng (Miễn phí)" : "Vé lượt theo giờ"},
                {"Nhân viên tiếp nhận:", session.getOperatorIn() != null ? session.getOperatorIn() : "system"}
        };
        new TicketReceiptDialog(
                owner,
                "Vé gửi xe thông minh - " + ticket,
                "VÉ GỬI XE THÔNG MINH (CHECK-IN)",
                Theme.PRIMARY,
                qrPayload,
                ticket + ".png",
                rows,
                "Vui lòng giữ mã QR để quét khi lấy xe"
        ).setVisible(true);
    }

    public static void showExitReceipt(Window owner, ParkingSession session, FeeBreakdown breakdown) {
        String ticket = session.getTicketCode() != null ? session.getTicketCode() : ("SP-" + session.getId());
        String qrPayload = "RECEIPT|TICKET=" + ticket
                + "|PLATE=" + session.getPlate()
                + "|OUT=" + FormatUtil.dateTime(session.getCheckout())
                + "|FEE=" + session.getFee()
                + "|METHOD=" + session.getPaymentMethod();
        String[][] rows = {
                {"Mã vé:", ticket},
                {"Biển số xe:", session.getPlate()},
                {"Vị trí trả:", session.getSpotCode()},
                {"Giờ vào:", FormatUtil.dateTime(session.getCheckin())},
                {"Giờ ra:", FormatUtil.dateTime(session.getCheckout())},
                {"Tổng thời gian gửi:", FormatUtil.duration(session.getCheckin(), session.getCheckout())},
                {"Chi tiết tính phí:", breakdown != null ? breakdown.explanation() : FormatUtil.money(session.getFee())},
                {"Phương thức TT:", session.getPaymentMethod()}
        };
        new TicketReceiptDialog(
                owner,
                "Biên lai thanh toán - " + ticket,
                "BIÊN LAI THANH TOÁN (CHECK-OUT)",
                Theme.SUCCESS,
                qrPayload,
                "BienLai_" + ticket + ".png",
                rows,
                "TỔNG THANH TOÁN: " + FormatUtil.money(session.getFee())
        ).setVisible(true);
    }

    private void saveQr() {
        JFileChooser fc = new JFileChooser();
        fc.setSelectedFile(new File(defaultFileName));
        if (fc.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
            try {
                File f = fc.getSelectedFile();
                if (!f.getName().toLowerCase().endsWith(".png")) {
                    f = new File(f.getAbsolutePath() + ".png");
                }
                QrCodeUtil.savePng(qrImage, f);
                Theme.showInfo(this, "Đã lưu mã QR tại:\n" + f.getAbsolutePath());
            } catch (Exception ex) {
                Theme.showError(this, "Không lưu được ảnh: " + ex.getMessage());
            }
        }
    }
}
