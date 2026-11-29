package vn.edu.parking.ui;

import vn.edu.parking.model.VehicleType;
import vn.edu.parking.util.FormatUtil;

import javax.swing.*;
import java.awt.*;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Các thành phần biểu đồ vẽ trực tiếp bằng Java2D cho màn hình Tổng quan.
 */
public final class ChartPanels {
    private ChartPanels() {
    }

    /**
     * Biểu đồ cột thể hiện doanh thu 7 ngày gần nhất.
     */
    public static class RevenueBarChartPanel extends JPanel {
        private Map<LocalDate, Long> data = new LinkedHashMap<>();

        public RevenueBarChartPanel() {
            setBackground(Color.WHITE);
            setPreferredSize(new Dimension(480, 260));
        }

        public void setData(Map<LocalDate, Long> data) {
            this.data = data != null ? data : new LinkedHashMap<>();
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

            int w = getWidth();
            int h = getHeight();
            int padLeft = 56, padRight = 20, padTop = 26, padBottom = 38;
            int chartW = Math.max(10, w - padLeft - padRight);
            int chartH = Math.max(10, h - padTop - padBottom);

            if (data.isEmpty()) {
                g2.setColor(Theme.TEXT_MUTED);
                g2.setFont(Theme.FONT_BODY);
                g2.drawString("Chưa có dữ liệu doanh thu.", w / 2 - 80, h / 2);
                g2.dispose();
                return;
            }

            long maxVal = data.values().stream().mapToLong(Long::longValue).max().orElse(0L);
            if (maxVal <= 0) {
                maxVal = 100_000L;
            }

            // Vẽ đường lưới ngang
            g2.setFont(new Font("Segoe UI", Font.PLAIN, 11));
            for (int i = 0; i <= 4; i++) {
                int y = padTop + chartH - (chartH * i / 4);
                g2.setColor(Theme.BORDER);
                g2.drawLine(padLeft, y, padLeft + chartW, y);
                long tickVal = (maxVal * i) / 4;
                String label = tickVal >= 1_000_000
                        ? String.format("%.1ftr", tickVal / 1_000_000.0)
                        : (tickVal >= 1_000 ? (tickVal / 1_000) + "k" : String.valueOf(tickVal));
                g2.setColor(Theme.TEXT_MUTED);
                FontMetrics fm = g2.getFontMetrics();
                g2.drawString(label, padLeft - fm.stringWidth(label) - 8, y + 4);
            }

            int count = data.size();
            int slotW = chartW / Math.max(1, count);
            int barW = Math.min(44, Math.max(18, slotW - 18));
            DateTimeFormatter fmt = DateTimeFormatter.ofPattern("dd/MM");

            int idx = 0;
            for (Map.Entry<LocalDate, Long> entry : data.entrySet()) {
                long val = entry.getValue();
                int barH = (int) Math.round(((double) val / maxVal) * chartH);
                int x = padLeft + idx * slotW + (slotW - barW) / 2;
                int y = padTop + chartH - barH;

                boolean isToday = entry.getKey().equals(LocalDate.now());
                g2.setColor(isToday ? Theme.PRIMARY : new Color(96, 165, 250));
                if (barH > 0) {
                    g2.fillRoundRect(x, y, barW, barH, 8, 8);
                } else {
                    g2.fillRect(x, padTop + chartH - 2, barW, 2);
                }

                // Hiển thị giá trị trên đỉnh cột
                if (val > 0) {
                    String valLabel = val >= 1_000_000
                            ? String.format("%.1ftr", val / 1_000_000.0)
                            : (val >= 1_000 ? (val / 1_000) + "k" : val + "đ");
                    g2.setColor(Theme.TEXT_PRIMARY);
                    g2.setFont(new Font("Segoe UI", Font.BOLD, 11));
                    FontMetrics fm = g2.getFontMetrics();
                    g2.drawString(valLabel, x + (barW - fm.stringWidth(valLabel)) / 2, Math.max(14, y - 5));
                }

                // Nhãn ngày bên dưới
                String dateStr = entry.getKey().format(fmt);
                g2.setColor(isToday ? Theme.PRIMARY : Theme.TEXT_MUTED);
                g2.setFont(new Font("Segoe UI", isToday ? Font.BOLD : Font.PLAIN, 11));
                FontMetrics fm = g2.getFontMetrics();
                g2.drawString(dateStr, x + (barW - fm.stringWidth(dateStr)) / 2, padTop + chartH + 18);
                idx++;
            }
            g2.dispose();
        }
    }

    /**
     * Biểu đồ vòng tròn (Donut) tỷ lệ lấp đầy toàn bãi và phân bổ theo loại xe.
     */
    public static class OccupancyDonutPanel extends JPanel {
        private int occupied;
        private int available;
        private int reserved;
        private int maintenance;
        private Map<VehicleType, int[]> byType = Map.of();

        public OccupancyDonutPanel() {
            setBackground(Color.WHITE);
            setPreferredSize(new Dimension(360, 260));
        }

        public void setData(int occupied, int available, int reserved, int maintenance, Map<VehicleType, int[]> byType) {
            this.occupied = occupied;
            this.available = available;
            this.reserved = reserved;
            this.maintenance = maintenance;
            this.byType = byType != null ? byType : Map.of();
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

            int total = Math.max(1, occupied + available + reserved + maintenance);
            int diameter = Math.min(150, Math.min(getWidth() / 2 - 20, getHeight() - 40));
            diameter = Math.max(96, diameter);
            int cx = 24;
            int cy = (getHeight() - diameter) / 2;

            int[] values = {occupied, reserved, available, maintenance};
            Color[] colors = {Theme.DANGER, Theme.WARNING, Theme.SUCCESS, new Color(148, 163, 184)};

            g2.setColor(Theme.BORDER);
            g2.fillOval(cx, cy, diameter, diameter);

            double startAngle = 90;
            for (int i = 0; i < values.length; i++) {
                if (values[i] <= 0) {
                    continue;
                }
                double sweep = -360.0 * values[i] / total;
                g2.setColor(colors[i]);
                g2.fillArc(cx, cy, diameter, diameter, (int) Math.round(startAngle), (int) Math.round(sweep));
                startAngle += sweep;
            }

            // Lỗ tròn giữa
            int inner = (int) (diameter * 0.58);
            int ix = cx + (diameter - inner) / 2;
            int iy = cy + (diameter - inner) / 2;
            g2.setColor(Color.WHITE);
            g2.fillOval(ix, iy, inner, inner);

            int pct = (int) Math.round(occupied * 100.0 / total);
            g2.setColor(Theme.TEXT_PRIMARY);
            g2.setFont(new Font("Segoe UI", Font.BOLD, 20));
            String pctText = pct + "%";
            FontMetrics fm = g2.getFontMetrics();
            g2.drawString(pctText, cx + (diameter - fm.stringWidth(pctText)) / 2, cy + diameter / 2 + 4);
            g2.setFont(new Font("Segoe UI", Font.PLAIN, 11));
            g2.setColor(Theme.TEXT_MUTED);
            String sub = "Lấp đầy";
            FontMetrics fm2 = g2.getFontMetrics();
            g2.drawString(sub, cx + (diameter - fm2.stringWidth(sub)) / 2, cy + diameter / 2 + 20);

            // Legend + thanh tiến trình từng loại xe ở bên phải
            int rx = cx + diameter + 26;
            int ry = 22;
            int rw = Math.max(120, getWidth() - rx - 16);

            String[] legendNames = {
                    "Đang sử dụng (" + occupied + ")",
                    "Đặt trước (" + reserved + ")",
                    "Còn trống (" + available + ")",
                    "Bảo trì (" + maintenance + ")"
            };
            for (int i = 0; i < legendNames.length; i++) {
                g2.setColor(colors[i]);
                g2.fillRoundRect(rx, ry + i * 20, 10, 10, 4, 4);
                g2.setColor(Theme.TEXT_PRIMARY);
                g2.setFont(new Font("Segoe UI", Font.PLAIN, 12));
                g2.drawString(legendNames[i], rx + 18, ry + 10 + i * 20);
            }

            int barY = ry + 96;
            for (VehicleType vt : VehicleType.values()) {
                int[] counts = byType.getOrDefault(vt, new int[]{0, 0});
                int occT = counts[0];
                int totT = counts[1];
                g2.setColor(Theme.TEXT_PRIMARY);
                g2.setFont(new Font("Segoe UI", Font.BOLD, 12));
                g2.drawString(vt.getLabel() + ": " + occT + "/" + totT, rx, barY);

                g2.setColor(Theme.BORDER);
                g2.fillRoundRect(rx, barY + 6, rw, 8, 6, 6);
                if (totT > 0 && occT > 0) {
                    int fillW = (int) Math.round((double) occT / totT * rw);
                    g2.setColor(vt == VehicleType.CAR ? Theme.PRIMARY
                            : (vt == VehicleType.ELECTRIC ? Theme.SUCCESS : Theme.WARNING));
                    g2.fillRoundRect(rx, barY + 6, Math.max(6, fillW), 8, 6, 6);
                }
                barY += 32;
            }
            g2.dispose();
        }
    }
}
