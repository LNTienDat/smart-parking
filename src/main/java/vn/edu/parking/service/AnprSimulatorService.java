package vn.edu.parking.service;

import vn.edu.parking.model.VehicleType;
import vn.edu.parking.util.FormatUtil;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Mô phỏng Camera nhận diện biển số (ANPR) tại cổng vào/cổng ra và tạo ảnh khung hình giả lập trực quan.
 */
public class AnprSimulatorService {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Pattern PLATE_PATTERN =
            Pattern.compile("([0-9]{2}[A-Z]{1,2}[0-9]?[-_.\\s]?[0-9]{3,5}(?:\\.[0-9]{2})?)");

    private static final String[] SAMPLE_MOTORBIKE_PLATES = {
            "59A1-684.21", "59P2-345.67", "29E1-779.12", "43C1-204.55", "51N3-918.04", "60B2-512.39"
    };
    private static final String[] SAMPLE_CAR_PLATES = {
            "51H-886.99", "30G-452.18", "43A-719.05", "51K-369.88", "29A-904.26", "60A-551.12"
    };
    private static final String[] SAMPLE_ELECTRIC_PLATES = {
            "59MD1-102.45", "51E-208.16", "29MD2-440.19", "43E-115.68"
    };

    public record CameraCapture(String detectedPlate, VehicleType suggestedType, BufferedImage frameImage, String sourceLabel) {
    }

    public CameraCapture simulateGateCapture(VehicleType preferredType) {
        VehicleType type = preferredType != null ? preferredType : VehicleType.MOTORBIKE;
        String plate = switch (type) {
            case CAR -> SAMPLE_CAR_PLATES[RANDOM.nextInt(SAMPLE_CAR_PLATES.length)];
            case ELECTRIC -> SAMPLE_ELECTRIC_PLATES[RANDOM.nextInt(SAMPLE_ELECTRIC_PLATES.length)];
            case MOTORBIKE -> SAMPLE_MOTORBIKE_PLATES[RANDOM.nextInt(SAMPLE_MOTORBIKE_PLATES.length)];
        };
        BufferedImage frame = renderSimulatedCameraFrame(plate, type, "CAM-GATE-01 [LIVE SIM]");
        return new CameraCapture(plate, type, frame, "Camera giả lập ANPR");
    }

    /**
     * Đọc biển số từ ảnh tải lên (trích xuất mẫu biển số Việt Nam từ tên file nếu có)
     * và vẽ khung camera ANPR kèm khung nhận diện biển số.
     */
    public CameraCapture analyzeUploadedImage(File imageFile, BufferedImage rawImage) {
        String nameUpper = imageFile.getName().toUpperCase();
        Matcher m = PLATE_PATTERN.matcher(nameUpper);
        String detected = "";
        if (m.find()) {
            detected = FormatUtil.normalizePlate(m.group(1).replace('_', '-'));
        }
        VehicleType guessedType = guessVehicleType(detected);

        int w = 420;
        int h = 190;
        BufferedImage frame = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = frame.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(new Color(15, 23, 42));
        g.fillRect(0, 0, w, h);

        if (rawImage != null) {
            double scale = Math.min((double) w / rawImage.getWidth(), (double) h / rawImage.getHeight());
            int dw = (int) (rawImage.getWidth() * scale);
            int dh = (int) (rawImage.getHeight() * scale);
            g.drawImage(rawImage, (w - dw) / 2, (h - dh) / 2, dw, dh, null);
        }

        drawCameraHud(g, w, h, detected.isEmpty() ? "CHƯA RÕ BIỂN SỐ" : detected, "CAM-UPLOAD [ANPR]");
        g.dispose();
        return new CameraCapture(detected, guessedType, frame, imageFile.getName());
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

        // Vẽ mặt đường & vạch kẻ làn xe
        g.setColor(new Color(51, 65, 85));
        g.fillPolygon(new int[]{40, w - 40, w, 0}, new int[]{110, 110, h, h}, 4);
        g.setColor(new Color(250, 204, 21));
        g.fillRect(w / 2 - 4, 128, 8, 20);
        g.fillRect(w / 2 - 4, 158, 8, 22);

        // Vẽ hình khối phương tiện đơn giản
        g.setColor(type == VehicleType.CAR ? new Color(59, 130, 246)
                : (type == VehicleType.ELECTRIC ? new Color(16, 185, 129) : new Color(249, 115, 22)));
        if (type == VehicleType.CAR) {
            g.fillRoundRect(110, 56, 200, 74, 24, 24);
            g.setColor(new Color(147, 197, 253));
            g.fillRoundRect(138, 64, 144, 26, 12, 12);
        } else {
            g.fillRoundRect(160, 54, 100, 78, 22, 22);
            g.setColor(new Color(226, 232, 240));
            g.fillOval(190, 62, 40, 22);
        }

        // Vẽ bảng biển số xe giả lập
        g.setColor(Color.WHITE);
        g.fillRoundRect(130, 104, 160, 38, 8, 8);
        g.setColor(new Color(15, 23, 42));
        g.setStroke(new BasicStroke(2f));
        g.drawRoundRect(130, 104, 160, 38, 8, 8);
        g.setFont(new Font("Consolas", Font.BOLD, 19));
        FontMetrics fm = g.getFontMetrics();
        int tx = 130 + (160 - fm.stringWidth(plate)) / 2;
        g.drawString(plate, tx, 130);

        drawCameraHud(g, w, h, plate, camId);
        g.dispose();
        return img;
    }

    private void drawCameraHud(Graphics2D g, int w, int h, String plateText, String camId) {
        g.setColor(new Color(15, 23, 42, 185));
        g.fillRect(0, 0, w, 26);
        g.setColor(new Color(34, 197, 94));
        g.fillOval(10, 8, 10, 10);
        g.setColor(Color.WHITE);
        g.setFont(new Font("Segoe UI", Font.BOLD, 11));
        g.drawString(camId, 26, 17);
        String time = LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss"));
        g.drawString(time, w - 128, 17);

        // Khung xanh lá nhận diện vùng biển số
        g.setColor(new Color(34, 197, 94));
        g.setStroke(new BasicStroke(2f));
        g.drawRect(122, 98, 176, 50);

        g.setColor(new Color(22, 163, 74));
        g.fillRect(122, 152, 176, 22);
        g.setColor(Color.WHITE);
        g.setFont(new Font("Segoe UI", Font.BOLD, 11));
        g.drawString("ANPR: " + plateText, 128, 167);
    }

    private VehicleType guessVehicleType(String plate) {
        if (plate.contains("MD")) {
            return VehicleType.ELECTRIC;
        }
        if (plate.matches("^[0-9]{2}[A-Z]-[0-9]{3}.*")) {
            return VehicleType.CAR;
        }
        return VehicleType.MOTORBIKE;
    }
}
