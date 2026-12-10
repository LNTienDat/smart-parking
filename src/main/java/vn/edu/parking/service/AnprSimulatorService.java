package vn.edu.parking.service;

import vn.edu.parking.model.VehicleType;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * Mô phỏng khung hình Camera ANPR tại cổng vào/ra và sinh biển số mẫu phục vụ quét giả lập.
 */
public class AnprSimulatorService {
    private static final SecureRandom RANDOM = new SecureRandom();

    private static final String[] SAMPLE_MOTORBIKE_PLATES = {
            "59A1-684.21", "59P2-345.67", "29E1-779.12", "43C1-204.55", "51N3-918.04", "60B2-512.39"
    };
    private static final String[] SAMPLE_CAR_PLATES = {
            "51H-886.99", "30G-452.18", "43A-719.05", "51K-369.88", "29A-904.26", "60A-551.12"
    };

    public record CameraCapture(String detectedPlate, VehicleType suggestedType, BufferedImage frameImage, String sourceLabel) {
    }

    public CameraCapture simulateGateCapture(VehicleType preferredType) {
        VehicleType type = preferredType != null ? preferredType : VehicleType.MOTORBIKE;
        String plate = switch (type) {
            case CAR -> SAMPLE_CAR_PLATES[RANDOM.nextInt(SAMPLE_CAR_PLATES.length)];
            case MOTORBIKE -> SAMPLE_MOTORBIKE_PLATES[RANDOM.nextInt(SAMPLE_MOTORBIKE_PLATES.length)];
        };
        BufferedImage frame = renderSimulatedCameraFrame(plate, type, "CAM-GATE-01 [LIVE SIM]");
        return new CameraCapture(plate, type, frame, "Camera giả lập ANPR");
    }

    public BufferedImage renderSimulatedCameraFrame(String plate, VehicleType type, String camId) {
        int w = 420;
        int h = 190;
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

        GradientPaint bg = new GradientPaint(0, 0, new Color(30, 41, 59), w, h, new Color(15, 23, 42));
        g.setPaint(bg);
        g.fillRect(0, 0, w, h);

        g.setColor(new Color(51, 65, 85));
        g.fillPolygon(new int[]{40, w - 40, w, 0}, new int[]{110, 110, h, h}, 4);
        g.setColor(new Color(250, 204, 21));
        g.fillRect(w / 2 - 4, 128, 8, 20);
        g.fillRect(w / 2 - 4, 158, 8, 22);

        g.setColor(type == VehicleType.CAR ? new Color(59, 130, 246) : new Color(249, 115, 22));
        if (type == VehicleType.CAR) {
            g.fillRoundRect(110, 56, 200, 74, 24, 24);
            g.setColor(new Color(147, 197, 253));
            g.fillRoundRect(138, 64, 144, 26, 12, 12);
        } else {
            g.fillRoundRect(160, 54, 100, 78, 22, 22);
            g.setColor(new Color(226, 232, 240));
            g.fillOval(190, 62, 40, 22);
        }

        g.setColor(Color.WHITE);
        g.fillRoundRect(130, 104, 160, 38, 8, 8);
        g.setColor(new Color(15, 23, 42));
        g.setStroke(new BasicStroke(2f));
        g.drawRoundRect(130, 104, 160, 38, 8, 8);
        g.setFont(new Font("Consolas", Font.BOLD, 19));
        FontMetrics fm = g.getFontMetrics();
        int tx = 130 + (160 - fm.stringWidth(plate)) / 2;
        g.drawString(plate, tx, 130);

        drawCameraHud(g, w, h, plate, camId, new Rectangle(122, 98, 176, 50));
        g.dispose();
        return img;
    }

    private void drawCameraHud(Graphics2D g, int w, int h, String plateText, String camId, Rectangle plateBox) {
        g.setColor(new Color(15, 23, 42, 185));
        g.fillRect(0, 0, w, 26);
        g.setColor(new Color(34, 197, 94));
        g.fillOval(10, 8, 10, 10);
        g.setColor(Color.WHITE);
        g.setFont(new Font("Segoe UI", Font.BOLD, 11));
        g.drawString(camId, 26, 17);
        String time = LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss"));
        g.drawString(time, w - 128, 17);

        g.setColor(new Color(34, 197, 94));
        g.setStroke(new BasicStroke(2f));
        g.drawRect(plateBox.x, plateBox.y, plateBox.width, plateBox.height);

        int labelW = Math.max(176, plateBox.width);
        int labelX = Math.min(w - labelW - 6, Math.max(6, plateBox.x));
        int labelY = Math.min(h - 24, plateBox.y + plateBox.height + 4);
        g.setColor(new Color(22, 163, 74));
        g.fillRect(labelX, labelY, labelW, 22);
        g.setColor(Color.WHITE);
        g.setFont(new Font("Segoe UI", Font.BOLD, 11));
        g.drawString("ANPR: " + plateText, labelX + 6, labelY + 15);
    }
}
