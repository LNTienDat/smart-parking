package vn.edu.parking.ui;

import vn.edu.parking.model.FeeBreakdown;
import vn.edu.parking.model.MonthlyPass;
import vn.edu.parking.model.ParkingSession;
import vn.edu.parking.model.ParkingSpot;
import vn.edu.parking.model.SpotStatus;
import vn.edu.parking.model.VehicleType;
import vn.edu.parking.service.AnprSimulatorService;
import vn.edu.parking.service.AuthService;
import vn.edu.parking.service.ParkingService;
import vn.edu.parking.service.FeeChangedException;
import vn.edu.parking.util.FormatUtil;
import vn.edu.parking.util.QrCodeUtil;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Màn hình Cổng thông minh: điều khiển Cổng vào (Camera ANPR giả lập + Nhận xe + Cấp vé QR)
 * và Cổng ra (Tra cứu nhanh + Tính phí tự động + Thanh toán QR + Mở Barie).
 */
public class SmartGatePanel extends JPanel {
    private final ParkingService parkingService;
    private final AuthService authService;
    private final AnprSimulatorService anprService = new AnprSimulatorService();
    private final Runnable onDataChanged;

    // Thành phần Cổng Vào
    private final JLabel entryBarrierBadge = createBarrierBadge("BARIE CỔNG VÀO: ĐANG ĐÓNG", Theme.DANGER);
    private final JLabel cameraPreview = new JLabel("", SwingConstants.CENTER);
    private final JTextField plateInField = new JTextField(16);
    private final JLabel monthlyBadge = new JLabel("Kiểm tra vé tháng tự động khi nhập biển số.");
    private final JComboBox<VehicleType> typeInCombo = new JComboBox<>(VehicleType.values());
    private final JComboBox<SpotChoice> spotInCombo = new JComboBox<>();
    private Timer entryBarrierTimer;

    // Thành phần Cổng Ra
    private final JLabel exitBarrierBadge = createBarrierBadge("BARIE CỔNG RA: ĐANG ĐÓNG", Theme.DANGER);
    private final JTextField exitSearchField = new JTextField(15);
    private final JComboBox<SessionChoice> parkedQuickCombo = new JComboBox<>();
    private final JLabel outInfoLabel = new JLabel("<html><span style='color:#64748b'>Nhập biển số / mã vé hoặc chọn xe trong danh sách để tính phí.</span></html>");
    private final JLabel outFeeLabel = new JLabel("0 đ");
    private final JComboBox<String> paymentMethodCombo = new JComboBox<>(new String[]{"Tiền mặt", "Chuyển khoản QR"});
    private final JLabel paymentQrLabel = new JLabel("", SwingConstants.CENTER);
    private final JButton checkoutBtn = Theme.button("Xác nhận thanh toán & Mở Barie ra", Theme.SUCCESS);
    private Timer exitBarrierTimer;
    private Timer plateLookupDebounceTimer;

    private ParkingSession selectedOutSession;
    private FeeBreakdown currentBreakdown;
    private List<ParkingSpot> cachedSpots = List.of();
    private Integer pendingManualSpotId;
    private boolean refreshingOutChoices;

    public SmartGatePanel(ParkingService parkingService, AuthService authService, Runnable onDataChanged) {
        this.parkingService = parkingService;
        this.authService = authService;
        this.onDataChanged = onDataChanged;

        setLayout(new BorderLayout(0, 14));
        setBackground(Theme.BG_APP);
        setBorder(new EmptyBorder(20, 24, 20, 24));

        JLabel title = new JLabel("Điều khiển Cổng thông minh");
        title.setFont(Theme.FONT_TITLE);
        title.setForeground(Theme.TEXT_PRIMARY);
        add(title, BorderLayout.NORTH);

        JPanel split = new JPanel(new GridLayout(1, 2, 18, 0));
        split.setOpaque(false);
        split.add(buildEntryGatePanel());
        split.add(buildExitGatePanel());
        add(split, BorderLayout.CENTER);

        showDefaultCameraFrame();
    }

    private JPanel buildEntryGatePanel() {
        JPanel card = Theme.cardPanel();
        card.setLayout(new BorderLayout(0, 12));

        JPanel header = new JPanel(new BorderLayout(8, 0));
        header.setOpaque(false);
        JLabel h = new JLabel("CỔNG VÀO");
        h.setFont(Theme.FONT_SUBTITLE);
        h.setForeground(Theme.PRIMARY);
        header.add(h, BorderLayout.WEST);
        header.add(entryBarrierBadge, BorderLayout.EAST);
        card.add(header, BorderLayout.NORTH);

        JPanel body = new JPanel();
        body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));
        body.setOpaque(false);

        // Khung Camera ANPR giả lập
        JPanel camBox = new JPanel(new BorderLayout(0, 6));
        camBox.setOpaque(false);
        cameraPreview.setPreferredSize(new Dimension(420, 155));
        cameraPreview.setMinimumSize(new Dimension(320, 145));
        cameraPreview.setBorder(BorderFactory.createLineBorder(Theme.BORDER, 1, true));
        cameraPreview.setOpaque(true);
        cameraPreview.setBackground(new Color(15, 23, 42));
        camBox.add(cameraPreview, BorderLayout.CENTER);

        JPanel camBtns = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 2));
        camBtns.setOpaque(false);
        JButton simCamBtn = Theme.button("Quét Camera giả lập", new Color(14, 116, 144));
        simCamBtn.addActionListener(e -> runSimulatedCamera());
        JButton uploadCamBtn = Theme.secondaryButton("Tải ảnh biển số...");
        uploadCamBtn.addActionListener(e -> uploadLicensePlateImage(uploadCamBtn));
        camBtns.add(simCamBtn);
        camBtns.add(uploadCamBtn);
        camBox.add(camBtns, BorderLayout.SOUTH);
        body.add(camBox);
        body.add(Box.createVerticalStrut(10));

        // Form nhập xe vào
        JPanel form = new JPanel(new GridBagLayout());
        form.setOpaque(false);
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(5, 4, 5, 4);
        c.anchor = GridBagConstraints.WEST;
        c.fill = GridBagConstraints.HORIZONTAL;

        c.gridx = 0; c.gridy = 0; c.weightx = 0;
        form.add(boldLabel("Biển số xe:"), c);
        c.gridx = 1; c.weightx = 1;
        plateInField.setFont(new Font("Consolas", Font.BOLD, 17));
        plateInField.setToolTipText("Ví dụ: 59A1-12345 hoặc 51H-886.99");
        plateLookupDebounceTimer = new Timer(220, e -> checkMonthlyPassHintAsync());
        plateLookupDebounceTimer.setRepeats(false);
        plateInField.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { plateLookupDebounceTimer.restart(); }
            @Override public void removeUpdate(DocumentEvent e) { plateLookupDebounceTimer.restart(); }
            @Override public void changedUpdate(DocumentEvent e) { plateLookupDebounceTimer.restart(); }
        });
        form.add(plateInField, c);

        c.gridx = 1; c.gridy = 1;
        monthlyBadge.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        monthlyBadge.setForeground(Theme.TEXT_MUTED);
        form.add(monthlyBadge, c);

        c.gridx = 0; c.gridy = 2; c.weightx = 0;
        form.add(boldLabel("Loại xe:"), c);
        c.gridx = 1; c.weightx = 1;
        typeInCombo.setFont(Theme.FONT_BODY);
        typeInCombo.addActionListener(e -> populateSpotChoices());
        form.add(typeInCombo, c);

        c.gridx = 0; c.gridy = 3; c.weightx = 0;
        form.add(boldLabel("Vị trí đỗ:"), c);
        c.gridx = 1; c.weightx = 1;
        spotInCombo.setFont(Theme.FONT_BODY);
        form.add(spotInCombo, c);

        body.add(form);
        card.add(body, BorderLayout.CENTER);

        JButton checkInBtn = Theme.button("Mở Barie & Nhận xe", Theme.PRIMARY);
        checkInBtn.setFont(new Font("Segoe UI", Font.BOLD, 14));
        checkInBtn.addActionListener(e -> performCheckIn());
        card.add(checkInBtn, BorderLayout.SOUTH);
        return card;
    }

    private JPanel buildExitGatePanel() {
        JPanel card = Theme.cardPanel();
        card.setLayout(new BorderLayout(0, 12));

        JPanel header = new JPanel(new BorderLayout(8, 0));
        header.setOpaque(false);
        JLabel h = new JLabel("CỔNG RA");
        h.setFont(Theme.FONT_SUBTITLE);
        h.setForeground(Theme.SUCCESS);
        header.add(h, BorderLayout.WEST);
        header.add(exitBarrierBadge, BorderLayout.EAST);
        card.add(header, BorderLayout.NORTH);

        JPanel body = new JPanel();
        body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));
        body.setOpaque(false);

        JPanel searchRow = new JPanel(new BorderLayout(8, 0));
        searchRow.setOpaque(false);
        exitSearchField.setFont(Theme.FONT_BODY);
        exitSearchField.setToolTipText("Nhập biển số, mã vé SP-..., mã vị trí M01 hoặc quét chuỗi QR vé xe");
        exitSearchField.addActionListener(e -> lookupForCheckout());
        JButton findBtn = Theme.button("Tìm xe", Theme.PRIMARY);
        findBtn.addActionListener(e -> lookupForCheckout());
        searchRow.add(exitSearchField, BorderLayout.CENTER);
        searchRow.add(findBtn, BorderLayout.EAST);

        JPanel quickRow = new JPanel(new BorderLayout(8, 0));
        quickRow.setOpaque(false);
        quickRow.add(boldLabel("Hoặc chọn nhanh:"), BorderLayout.WEST);
        parkedQuickCombo.setFont(Theme.FONT_BODY);
        parkedQuickCombo.addActionListener(e -> {
            if (refreshingOutChoices) return;
            Object sel = parkedQuickCombo.getSelectedItem();
            if (sel instanceof SessionChoice sc && sc.session != null) {
                selectSessionForCheckout(sc.session);
            } else {
                clearCheckout("Chọn xe hoặc nhập biển số / mã vé để tính phí.");
            }
        });
        quickRow.add(parkedQuickCombo, BorderLayout.CENTER);

        JPanel topLookup = new JPanel(new GridLayout(2, 1, 0, 8));
        topLookup.setOpaque(false);
        topLookup.setMaximumSize(new Dimension(2000, 76));
        topLookup.add(searchRow);
        topLookup.add(quickRow);
        body.add(topLookup);
        body.add(Box.createVerticalStrut(12));

        // Thẻ thông tin tính phí
        JPanel detailBox = new JPanel(new BorderLayout(12, 10));
        detailBox.setBackground(Theme.MUTED_BG);
        detailBox.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(Theme.BORDER, 1, true),
                new EmptyBorder(14, 16, 14, 16)
        ));
        outInfoLabel.setFont(Theme.FONT_BODY);
        detailBox.add(outInfoLabel, BorderLayout.CENTER);

        paymentQrLabel.setPreferredSize(new Dimension(135, 135));
        paymentQrLabel.setBorder(BorderFactory.createLineBorder(Theme.BORDER, 1, true));
        paymentQrLabel.setOpaque(true);
        paymentQrLabel.setBackground(Color.WHITE);
        paymentQrLabel.setVisible(false);
        detailBox.add(paymentQrLabel, BorderLayout.EAST);
        body.add(detailBox);
        body.add(Box.createVerticalStrut(12));

        JPanel payRow = new JPanel(new GridLayout(2, 2, 10, 8));
        payRow.setOpaque(false);
        payRow.setMaximumSize(new Dimension(2000, 74));
        payRow.add(boldLabel("Phương thức thanh toán:"));
        paymentMethodCombo.setFont(Theme.FONT_BODY);
        paymentMethodCombo.setToolTipText("QR chuyển khoản hiện là mô phỏng; chưa kết nối ngân hàng hoặc xác nhận tiền vào.");
        paymentMethodCombo.addActionListener(e -> updatePaymentQrVisibility());
        payRow.add(paymentMethodCombo);

        payRow.add(boldLabel("Tổng tiền thanh toán:"));
        outFeeLabel.setFont(new Font("Segoe UI", Font.BOLD, 24));
        outFeeLabel.setForeground(Theme.DANGER);
        outFeeLabel.setHorizontalAlignment(SwingConstants.RIGHT);
        payRow.add(outFeeLabel);
        body.add(payRow);

        card.add(body, BorderLayout.CENTER);

        checkoutBtn.setEnabled(false);
        checkoutBtn.setFont(new Font("Segoe UI", Font.BOLD, 14));
        checkoutBtn.addActionListener(e -> performCheckOut());
        card.add(checkoutBtn, BorderLayout.SOUTH);
        return card;
    }

    public void refreshData(List<ParkingSpot> spots, List<ParkingSession> parkedSessions) {
        this.cachedSpots = spots != null ? spots : List.of();
        populateSpotChoices();

        Long prevId = selectedOutSession != null ? selectedOutSession.getId() : null;
        ParkingSession latest = null;
        refreshingOutChoices = true;
        try {
            parkedQuickCombo.removeAllItems();
            parkedQuickCombo.addItem(new SessionChoice(null, "-- Chọn xe đang trong bãi (" + parkedSessions.size() + ") --"));
            for (ParkingSession s : parkedSessions) {
                String label = s.getPlate() + "  |  Ô " + s.getSpotCode() + "  |  " + FormatUtil.shortDateTime(s.getCheckin());
                SessionChoice item = new SessionChoice(s, label);
                parkedQuickCombo.addItem(item);
                if (prevId != null && prevId.equals(s.getId())) {
                    latest = s;
                    parkedQuickCombo.setSelectedItem(item);
                }
            }
        } finally {
            refreshingOutChoices = false;
        }
        if (prevId != null) {
            if (latest != null) selectSessionForCheckout(latest);
            else clearCheckout("Lượt gửi đã kết thúc. Vui lòng chọn xe khác.");
        }
    }

    public void preselectSpotForCheckIn(ParkingSpot spot) {
        if (spot == null) {
            return;
        }
        this.pendingManualSpotId = spot.getId();
        typeInCombo.setSelectedItem(spot.getVehicleType());
        populateSpotChoices();
        plateInField.requestFocusInWindow();
    }

    public void loadSessionForCheckOut(String plateOrTicket) {
        exitSearchField.setText(plateOrTicket);
        lookupForCheckout();
    }

    private void populateSpotChoices() {
        VehicleType selectedType = (VehicleType) typeInCombo.getSelectedItem();
        SpotChoice previous = (SpotChoice) spotInCombo.getSelectedItem();
        Integer selectedId = pendingManualSpotId != null ? pendingManualSpotId
                : (previous != null && previous.spot != null ? previous.spot.getId() : null);
        spotInCombo.removeAllItems();
        SpotChoice toSelect = null;
        for (ParkingSpot s : cachedSpots) {
            if (s.getVehicleType() == selectedType && !s.isOccupied() && s.getStatus() != SpotStatus.MAINTENANCE) {
                String tag = s.getStatus() == SpotStatus.RESERVED ? " [Đặt trước]" : "";
                SpotChoice item = new SpotChoice(s, s.getCode() + " (" + s.getZone() + ")" + tag);
                spotInCombo.addItem(item);
                if (selectedId != null && selectedId.equals(s.getId())) {
                    toSelect = item;
                }
            }
        }
        if (toSelect != null) {
            spotInCombo.setSelectedItem(toSelect);
        }
        pendingManualSpotId = null;
    }

    private void showDefaultCameraFrame() {
        BufferedImage img = anprService.renderSimulatedCameraFrame("SAN SANG QUET", VehicleType.CAR, "CAM-GATE-01 [STANDBY]");
        cameraPreview.setIcon(new ImageIcon(img));
    }

    private void uploadLicensePlateImage(JButton uploadCamBtn) {
        JFileChooser fc = new JFileChooser();
        fc.setDialogTitle("Chọn ảnh biển số xe");
        if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        try {
            java.io.File file = fc.getSelectedFile();
            BufferedImage raw = javax.imageio.ImageIO.read(file);
            if (raw == null) {
                Theme.showError(this, "Không đọc được tệp ảnh đã chọn.");
                return;
            }
            uploadCamBtn.setEnabled(false);
            uploadCamBtn.setText("Đang nhận diện...");
            new SwingWorker<AnprSimulatorService.CameraCapture, Void>() {
                @Override
                protected AnprSimulatorService.CameraCapture doInBackground() {
                    return anprService.analyzeUploadedImage(file, raw);
                }

                @Override
                protected void done() {
                    uploadCamBtn.setEnabled(true);
                    uploadCamBtn.setText("Tải ảnh biển số...");
                    try {
                        AnprSimulatorService.CameraCapture cap = get();
                        cameraPreview.setIcon(new ImageIcon(cap.frameImage()));
                        if (cap.detectedPlate() != null && !cap.detectedPlate().isBlank()) {
                            plateInField.setText(cap.detectedPlate());
                            if (cap.suggestedType() != null) {
                                typeInCombo.setSelectedItem(cap.suggestedType());
                            }
                        } else {
                            plateInField.setText("");
                        }
                        checkMonthlyPassHintAsync();
                    } catch (Exception ex) {
                        Theme.showError(SmartGatePanel.this, "Lỗi nhận diện ảnh: " + ex.getMessage());
                    }
                }
            }.execute();
        } catch (Exception ex) {
            uploadCamBtn.setEnabled(true);
            uploadCamBtn.setText("Tải ảnh biển số...");
            Theme.showError(this, "Lỗi tải ảnh: " + ex.getMessage());
        }
    }

    private void runSimulatedCamera() {
        VehicleType t = (VehicleType) typeInCombo.getSelectedItem();
        AnprSimulatorService.CameraCapture cap = anprService.simulateGateCapture(t);
        cameraPreview.setIcon(new ImageIcon(cap.frameImage()));
        plateInField.setText(cap.detectedPlate());
        typeInCombo.setSelectedItem(cap.suggestedType());
    }

    private void checkMonthlyPassHintAsync() {
        String plate = FormatUtil.normalizePlate(plateInField.getText());
        if (!FormatUtil.isValidPlate(plate)) {
            monthlyBadge.setText("Kiểm tra vé tháng tự động khi nhập biển số.");
            monthlyBadge.setForeground(Theme.TEXT_MUTED);
            return;
        }
        new SwingWorker<MonthlyPass, Void>() {
            @Override
            protected MonthlyPass doInBackground() throws Exception {
                return parkingService.findActivePassForPlate(plate);
            }

            @Override
            protected void done() {
                if (!plate.equals(FormatUtil.normalizePlate(plateInField.getText()))) {
                    return;
                }
                try {
                    MonthlyPass pass = get();
                    if (pass != null) {
                        String spotText = pass.getAssignedSpotCode() != null ? (" | Ô cố định: " + pass.getAssignedSpotCode()) : "";
                        monthlyBadge.setText("[VÉ THÁNG] " + pass.getOwnerName() + " - HSD: " + FormatUtil.date(pass.getEndDate()) + spotText);
                        monthlyBadge.setForeground(Theme.SUCCESS);
                    } else {
                        monthlyBadge.setText("Khách vãng lai (Tính phí theo lượt giờ)");
                        monthlyBadge.setForeground(Theme.PRIMARY);
                    }
                } catch (Exception ignored) {
                }
            }
        }.execute();
    }

    private void performCheckIn() {
        try {
            String plate = plateInField.getText();
            VehicleType type = (VehicleType) typeInCombo.getSelectedItem();
            SpotChoice spotChoice = (SpotChoice) spotInCombo.getSelectedItem();
            Integer manualSpotId = (spotChoice != null && spotChoice.spot != null) ? spotChoice.spot.getId() : null;

            ParkingService.CheckInResult res = parkingService.checkIn(
                    plate, type, manualSpotId, authService.getCurrentUsername(), ""
            );

            setEntryBarrierOpen(true);
            BufferedImage liveImg = anprService.renderSimulatedCameraFrame(res.session().getPlate(), type, "CAM-GATE-01 [PASSED]");
            cameraPreview.setIcon(new ImageIcon(liveImg));

            plateInField.setText("");
            onDataChanged.run();
            TicketReceiptDialog.showEntryTicket(SwingUtilities.getWindowAncestor(this), res.session());
            scheduleEntryBarrierClose();
        } catch (Exception ex) {
            Theme.showError(this, ex.getMessage());
        }
    }

    private void lookupForCheckout() {
        try {
            ParkingSession s = parkingService.findActiveByPlateOrTicket(exitSearchField.getText());
            if (s == null) {
                selectedOutSession = null;
                currentBreakdown = null;
                checkoutBtn.setEnabled(false);
                outInfoLabel.setText("<html><span style='color:#dc2626'><b>Không tìm thấy xe đang đỗ khớp với từ khóa.</b></span></html>");
                outFeeLabel.setText("0 đ");
                paymentQrLabel.setVisible(false);
                return;
            }
            selectSessionForCheckout(s);
        } catch (Exception ex) {
            clearCheckout("Không thể tra cứu xe. Vui lòng thử lại.");
            Theme.showError(this, ex.getMessage());
        }
    }

    private void selectSessionForCheckout(ParkingSession s) {
        try {
            LocalDateTime now = LocalDateTime.now();
            showCheckoutQuote(s, parkingService.previewFee(s, now), now);
        } catch (Exception ex) {
            clearCheckout("Không thể tính phí. Vui lòng tra cứu lại xe.");
            Theme.showError(this, ex.getMessage());
        }
    }

    private void clearCheckout(String message) {
        selectedOutSession = null;
        currentBreakdown = null;
        checkoutBtn.setEnabled(false);
        outInfoLabel.setText(message);
        outFeeLabel.setText("0 đ");
        paymentQrLabel.setVisible(false);
    }

    private void showCheckoutQuote(ParkingSession s, FeeBreakdown quote, LocalDateTime now) {
            this.selectedOutSession = s;
            this.currentBreakdown = quote;

            String ticket = s.getTicketCode() != null ? s.getTicketCode() : ("SP-" + s.getId());
            outInfoLabel.setText("<html>"
                    + "<b>Mã vé:</b> " + ticket + "<br>"
                    + "<b>Biển số:</b> <span style='color:#2563eb'>" + s.getPlate() + "</span> (" + s.getVehicleType().getLabel() + ")<br>"
                    + "<b>Vị trí:</b> " + s.getSpotCode() + " (" + s.getZone() + ")<br>"
                    + "<b>Giờ vào:</b> " + FormatUtil.dateTime(s.getCheckin()) + "<br>"
                    + "<b>Thời gian đỗ:</b> " + FormatUtil.duration(s.getCheckin(), now) + "<br>"
                    + "<b>Diễn giải phí:</b> " + currentBreakdown.explanation()
                    + "</html>");
            outFeeLabel.setText(FormatUtil.money(currentBreakdown.finalFee()));
            if (currentBreakdown.monthlyPassApplied()) {
                paymentMethodCombo.setModel(new DefaultComboBoxModel<>(new String[]{"Vé tháng (Miễn phí)"}));
                paymentMethodCombo.setEnabled(false);
            } else {
                String prevMethod = (String) paymentMethodCombo.getSelectedItem();
                paymentMethodCombo.setModel(new DefaultComboBoxModel<>(new String[]{"Tiền mặt", "Chuyển khoản QR"}));
                if ("Chuyển khoản QR".equals(prevMethod)) {
                    paymentMethodCombo.setSelectedItem("Chuyển khoản QR");
                }
                paymentMethodCombo.setEnabled(true);
            }
            checkoutBtn.setEnabled(true);
            updatePaymentQrVisibility();
    }

    private void updatePaymentQrVisibility() {
        boolean isQr = "Chuyển khoản QR".equals(paymentMethodCombo.getSelectedItem())
                && selectedOutSession != null && currentBreakdown != null && currentBreakdown.finalFee() > 0;
        if (isQr) {
            String payPayload = "SMARTPARKING-PAY|PLATE=" + selectedOutSession.getPlate()
                    + "|AMOUNT=" + currentBreakdown.finalFee()
                    + "|TICKET=" + selectedOutSession.getTicketCode();
            paymentQrLabel.setIcon(new ImageIcon(QrCodeUtil.createQrImage(payPayload, 128)));
            paymentQrLabel.setVisible(true);
        } else {
            paymentQrLabel.setVisible(false);
        }
        revalidate();
        repaint();
    }

    private void performCheckOut() {
        if (selectedOutSession == null) {
            return;
        }
        try {
            String method = (String) paymentMethodCombo.getSelectedItem();
            ParkingService.CheckOutResult res = parkingService.checkOut(
                    selectedOutSession.getId(), method, authService.getCurrentUsername(), currentBreakdown.finalFee()
            );

            setExitBarrierOpen(true);
            selectedOutSession = null;
            currentBreakdown = null;
            checkoutBtn.setEnabled(false);
            exitSearchField.setText("");
            outInfoLabel.setText("<html><span style='color:#16a34a'><b>Đã hoàn tất thanh toán và mở barie cho xe ra!</b></span></html>");
            outFeeLabel.setText("0 đ");
            paymentQrLabel.setVisible(false);

            onDataChanged.run();
            TicketReceiptDialog.showExitReceipt(SwingUtilities.getWindowAncestor(this), res.session(), res.breakdown());
            scheduleExitBarrierClose();
        } catch (FeeChangedException ex) {
            showCheckoutQuote(ex.getSession(), ex.getBreakdown(), LocalDateTime.now());
            Theme.showInfo(this, "Phí mới: " + FormatUtil.money(ex.getBreakdown().finalFee())
                    + ". Giao dịch chưa được ghi nhận. Vui lòng kiểm tra và bấm xác nhận lại.");
        } catch (Exception ex) {
            Theme.showError(this, ex.getMessage());
        }
    }

    private void setEntryBarrierOpen(boolean open) {
        if (entryBarrierTimer != null) {
            entryBarrierTimer.stop();
        }
        entryBarrierBadge.setText(open ? "BARIE CỔNG VÀO: ĐANG MỞ" : "BARIE CỔNG VÀO: ĐANG ĐÓNG");
        entryBarrierBadge.setBackground(open ? Theme.SUCCESS : Theme.DANGER);
    }

    private void scheduleEntryBarrierClose() {
        if (entryBarrierTimer != null) {
            entryBarrierTimer.stop();
        }
        entryBarrierTimer = new Timer(3500, e -> setEntryBarrierOpen(false));
        entryBarrierTimer.setRepeats(false);
        entryBarrierTimer.start();
    }

    private void setExitBarrierOpen(boolean open) {
        if (exitBarrierTimer != null) {
            exitBarrierTimer.stop();
        }
        exitBarrierBadge.setText(open ? "BARIE CỔNG RA: ĐANG MỞ" : "BARIE CỔNG RA: ĐANG ĐÓNG");
        exitBarrierBadge.setBackground(open ? Theme.SUCCESS : Theme.DANGER);
    }

    private void scheduleExitBarrierClose() {
        if (exitBarrierTimer != null) {
            exitBarrierTimer.stop();
        }
        exitBarrierTimer = new Timer(3500, e -> setExitBarrierOpen(false));
        exitBarrierTimer.setRepeats(false);
        exitBarrierTimer.start();
    }

    private static JLabel createBarrierBadge(String text, Color bg) {
        JLabel l = new JLabel(text);
        l.setOpaque(true);
        l.setBackground(bg);
        l.setForeground(Color.WHITE);
        l.setFont(new Font("Segoe UI", Font.BOLD, 11));
        l.setBorder(new EmptyBorder(5, 10, 5, 10));
        return l;
    }

    private static JLabel boldLabel(String text) {
        JLabel l = new JLabel(text);
        l.setFont(Theme.FONT_BOLD);
        l.setForeground(Theme.TEXT_PRIMARY);
        return l;
    }

    private record SpotChoice(ParkingSpot spot, String label) {
        @Override public String toString() { return label; }
    }

    private record SessionChoice(ParkingSession session, String label) {
        @Override public String toString() { return label; }
    }
}
