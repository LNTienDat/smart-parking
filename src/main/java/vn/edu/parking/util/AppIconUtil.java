package vn.edu.parking.util;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.List;

/**
 * Tạo biểu tượng (App Icon) vector sắc nét bằng Java2D cho cửa sổ và thanh Taskbar.
 */
public final class AppIconUtil {
    private static final List<Image> CACHED_ICONS = List.of(
            createIcon(16),
            createIcon(32),
            createIcon(64)
    );

    private AppIconUtil() {
    }

    public static List<Image> getIcons() {
        return CACHED_ICONS;
    }

    private static BufferedImage createIcon(int size) {
        BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);

        int pad = Math.max(1, size / 16);
        int arc = Math.max(4, size / 4);

        GradientPaint gp = new GradientPaint(0, 0, new Color(37, 99, 235), size, size, new Color(15, 23, 42));
        g.setPaint(gp);
        g.fillRoundRect(pad, pad, size - pad * 2, size - pad * 2, arc, arc);

        // Chữ P nổi bật
        g.setColor(Color.WHITE);
        g.setFont(new Font("Segoe UI", Font.BOLD, (int) Math.round(size * 0.62)));
        FontMetrics fm = g.getFontMetrics();
        int tx = (size - fm.stringWidth("P")) / 2 - Math.max(0, size / 24);
        int ty = (size - fm.getHeight()) / 2 + fm.getAscent();
        g.drawString("P", tx, ty);

        // Chấm tín hiệu thông minh màu xanh lá ở góc phải trên
        int dot = Math.max(3, size / 5);
        g.setColor(new Color(34, 197, 94));
        g.fillOval(size - dot - pad * 2, pad * 2, dot, dot);

        g.dispose();
        return img;
    }
}
