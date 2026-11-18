package vn.edu.parking.ui;

import vn.edu.parking.model.FeeBreakdown;
import vn.edu.parking.model.ParkingSession;
import vn.edu.parking.util.FormatUtil;
import vn.edu.parking.util.QrCodeUtil;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.awt.print.PrinterJob;
import java.io.File;

/**
 * Hộp thoại hiển thị Vé gửi xe thông minh (có mã QR) hoặc Biên lai thanh toán khi xe ra.
 */
public class TicketReceiptDialog extends JDialog {
    private final BufferedImage qrImage;
    private final String defaultFileName;
    private final JPanel printableBody;

    private TicketReceiptDialog(Window owner, String title, String headerBanner, Color bannerColor,
                                String qrContent, String defaultFileName, String[][] rows, String highlightTotal) {
        super(owner, title, ModalityType.APPLICATION_MODAL);
        this.qrImage = QrCodeUtil.createQrImage(qrContent, 185);
        this.defaultFileName = defaultFileName;

        setSize(540, 600);
        setLocationRelativeTo(owner);
        Theme.applyAppIcon(this);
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

        printableBody = new JPanel();
        printableBody.setLayout(new BoxLayout(printableBody, BoxLayout.Y_AXIS));
        printableBody.setBackground(Color.WHITE);
        printableBody.setBorder(new EmptyBorder(18, 24, 14, 24));

        JLabel qrLabel = new JLabel(new ImageIcon(qrImage));
        qrLabel.setAlignmentX(Component.CENTER_ALIGNMENT);
        qrLabel.setBorder(BorderFactory.createLineBorder(Theme.BORDER, 1, true));
        printableBody.add(qrLabel);
        printableBody.add(Box.createVerticalStrut(14));

        JPanel infoGrid = new JPanel(new GridBagLayout());
        infoGrid.setBackground(Color.WHITE);
        infoGrid.setMaximumSize(new Dimension(480, 300));
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(4, 4, 4, 4);
        c.fill = GridBagConstraints.HORIZONTAL;
        for (int i = 0; i < rows.length; i++) {
            c.gridy = i;
            c.gridx = 0;
            c.weightx = 0.35;
            c.anchor = GridBagConstraints.NORTHWEST;
            JLabel k = new JLabel(rows[i][0]);
            k.setFont(Theme.FONT_BODY);
            k.setForeground(Theme.TEXT_MUTED);
            infoGrid.add(k, c);

            c.gridx = 1;
            c.weightx = 0.65;
            c.anchor = GridBagConstraints.NORTHEAST;
            JLabel v = new JLabel("<html><div style='text-align:right'>" + rows[i][1] + "</div></html>", SwingConstants.RIGHT);
            v.setFont(Theme.FONT_BOLD);
            v.setForeground(Theme.TEXT_PRIMARY);
            infoGrid.add(v, c);
        }
        printableBody.add(infoGrid);

        if (highlightTotal != null) {
            printableBody.add(Box.createVerticalStrut(14));
            JPanel totalBox = new JPanel(new BorderLayout());
            totalBox.setBackground(Theme.PRIMARY_SOFT);
            totalBox.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(Theme.PRIMARY, 1, true),
                    new EmptyBorder(10, 14, 10, 14)
            ));
            totalBox.setMaximumSize(new Dimension(480, 50));
            JLabel lbl = new JLabel(highlightTotal, SwingConstants.CENTER);
            lbl.setFont(new Font("Segoe UI", Font.BOLD, 16));
            lbl.setForeground(Theme.PRIMARY);
            totalBox.add(lbl);
            printableBody.add(totalBox);
        }
        add(printableBody, BorderLayout.CENTER);

        JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 12));
        footer.setBackground(Theme.MUTED_BG);
        JButton printBtn = Theme.secondaryButton("In phiếu");
        printBtn.addActionListener(e -> printTicket());
        JButton saveBtn = Theme.secondaryButton("Lưu ảnh QR (PNG)");
        saveBtn.addActionListener(e -> saveQr());
        JButton closeBtn = Theme.button("Đóng", Theme.PRIMARY);
        closeBtn.addActionListener(e -> dispose());
        footer.add(printBtn);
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

    private void printTicket() {
        PrinterJob job = PrinterJob.getPrinterJob();
        job.setJobName(getTitle());
        job.setPrintable((graphics, pageFormat, pageIndex) -> {
            if (pageIndex > 0) {
                return java.awt.print.Printable.NO_SUCH_PAGE;
            }
            Graphics2D g2 = (Graphics2D) graphics;
            g2.translate(pageFormat.getImageableX(), pageFormat.getImageableY());
            double scale = Math.min(
                    pageFormat.getImageableWidth() / printableBody.getWidth(),
                    pageFormat.getImageableHeight() / printableBody.getHeight()
            );
            if (scale < 1.0) {
                g2.scale(scale, scale);
            }
            printableBody.printAll(g2);
            return java.awt.print.Printable.PAGE_EXISTS;
        });
        if (job.printDialog()) {
            try {
                job.print();
                Theme.showInfo(this, "Đã gửi lệnh in thành công!");
            } catch (Exception ex) {
                Theme.showError(this, "Không thể in phiếu: " + ex.getMessage());
            }
        }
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
