package vn.edu.parking.ui;

import vn.edu.parking.model.DashboardStats;
import vn.edu.parking.model.PricingRule;
import vn.edu.parking.model.VehicleType;
import vn.edu.parking.util.FormatUtil;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.util.Map;

/**
 * Màn hình Tổng quan hiển thị các chỉ số KPI, biểu đồ doanh thu 7 ngày và công suất bãi xe.
 */
public class DashboardPanel extends JPanel {
    private final JLabel availValue = new JLabel("—");
    private final JLabel availSub = new JLabel("Tổng số vị trí: —");
    private final JLabel parkedValue = new JLabel("—");
    private final JLabel parkedSub = new JLabel("Tỷ lệ lấp đầy: —");
    private final JLabel revValue = new JLabel("—");
    private final JLabel revSub = new JLabel("Tháng này: —");
    private final JLabel passValue = new JLabel("—");
    private final JLabel passSub = new JLabel("Đang còn hiệu lực");

    private final ChartPanels.RevenueBarChartPanel revenueChart = new ChartPanels.RevenueBarChartPanel();
    private final ChartPanels.OccupancyDonutPanel occupancyChart = new ChartPanels.OccupancyDonutPanel();
    private final JLabel pricingSummaryLabel = new JLabel("Đang tải bảng giá...");

    public DashboardPanel(Runnable onRefresh) {
        setLayout(new BorderLayout(0, 16));
        setBackground(Theme.BG_APP);
        setBorder(new EmptyBorder(20, 24, 20, 24));

        JPanel topBar = new JPanel(new BorderLayout());
        topBar.setOpaque(false);
        JLabel title = new JLabel("Tổng quan vận hành bãi xe");
        title.setFont(Theme.FONT_TITLE);
        title.setForeground(Theme.TEXT_PRIMARY);
        JButton refreshBtn = Theme.secondaryButton("Làm mới số liệu");
        refreshBtn.addActionListener(e -> onRefresh.run());
        topBar.add(title, BorderLayout.WEST);
        topBar.add(refreshBtn, BorderLayout.EAST);
        add(topBar, BorderLayout.NORTH);

        JPanel center = new JPanel(new BorderLayout(0, 16));
        center.setOpaque(false);

        JPanel kpiGrid = new JPanel(new GridLayout(1, 4, 14, 0));
        kpiGrid.setOpaque(false);
        kpiGrid.add(Theme.kpiCard("CHỖ TRỐNG SẴN SÀNG", availValue, availSub, Theme.SUCCESS));
        kpiGrid.add(Theme.kpiCard("XE ĐANG TRONG BÃI", parkedValue, parkedSub, Theme.PRIMARY));
        kpiGrid.add(Theme.kpiCard("DOANH THU HÔM NAY", revValue, revSub, Theme.PURPLE));
        kpiGrid.add(Theme.kpiCard("VÉ THÁNG HOẠT ĐỘNG", passValue, passSub, Theme.WARNING));
        center.add(kpiGrid, BorderLayout.NORTH);

        JPanel chartsRow = new JPanel(new GridLayout(1, 2, 16, 0));
        chartsRow.setOpaque(false);

        JPanel revCard = Theme.cardPanel();
        revCard.setLayout(new BorderLayout(0, 10));
        JLabel revTitle = new JLabel("Biểu đồ doanh thu 7 ngày gần nhất");
        revTitle.setFont(Theme.FONT_SUBTITLE);
        revCard.add(revTitle, BorderLayout.NORTH);
        revCard.add(revenueChart, BorderLayout.CENTER);

        JPanel occCard = Theme.cardPanel();
        occCard.setLayout(new BorderLayout(0, 10));
        JLabel occTitle = new JLabel("Phân bổ công suất theo khu vực & loại xe");
        occTitle.setFont(Theme.FONT_SUBTITLE);
        occCard.add(occTitle, BorderLayout.NORTH);
        occCard.add(occupancyChart, BorderLayout.CENTER);

        chartsRow.add(revCard);
        chartsRow.add(occCard);
        center.add(chartsRow, BorderLayout.CENTER);

        JPanel pricingCard = Theme.cardPanel();
        pricingCard.setLayout(new BorderLayout(0, 6));
        JLabel pTitle = new JLabel("Bảng giá dịch vụ đang áp dụng");
        pTitle.setFont(Theme.FONT_SUBTITLE);
        pricingSummaryLabel.setFont(Theme.FONT_BODY);
        pricingSummaryLabel.setForeground(Theme.TEXT_PRIMARY);
        pricingCard.add(pTitle, BorderLayout.NORTH);
        pricingCard.add(pricingSummaryLabel, BorderLayout.CENTER);
        center.add(pricingCard, BorderLayout.SOUTH);

        add(center, BorderLayout.CENTER);
    }

    public void updateData(DashboardStats stats, Map<VehicleType, PricingRule> pricing) {
        if (stats == null) {
            return;
        }
        availValue.setText(stats.getAvailableSpots() + " / " + stats.getTotalSpots());
        availSub.setText("Đặt trước: " + stats.getReservedSpots() + "  |  Bảo trì: " + stats.getMaintenanceSpots());

        parkedValue.setText(String.valueOf(stats.getParkedCount()));
        int pct = stats.getTotalSpots() > 0
                ? (int) Math.round(stats.getOccupiedSpots() * 100.0 / stats.getTotalSpots())
                : 0;
        parkedSub.setText("Đang chiếm chỗ: " + stats.getOccupiedSpots() + " ô (" + pct + "%)");

        revValue.setText(FormatUtil.money(stats.getTodayRevenue()));
        revSub.setText("Doanh thu tháng: " + FormatUtil.money(stats.getMonthRevenue()));

        passValue.setText(String.valueOf(stats.getActiveMonthlyPasses()));
        passSub.setText("Thẻ vé tháng còn hiệu lực hôm nay");

        revenueChart.setData(stats.getDailyRevenues());
        occupancyChart.setData(
                stats.getOccupiedSpots(),
                stats.getAvailableSpots(),
                stats.getReservedSpots(),
                stats.getMaintenanceSpots(),
                stats.getOccupancyByType()
        );

        if (pricing != null && !pricing.isEmpty()) {
            StringBuilder sb = new StringBuilder("<html>");
            for (VehicleType vt : VehicleType.values()) {
                PricingRule r = pricing.get(vt);
                if (r != null) {
                    sb.append("<b>").append(vt.getLabel()).append(":</b> ")
                            .append(FormatUtil.money(r.getHourlyRate())).append("/giờ");
                    if (r.getFreeMinutes() > 0) {
                        sb.append(" (miễn phí ").append(r.getFreeMinutes()).append(" phút đầu)");
                    }
                    sb.append(" • Phụ thu qua đêm: ").append(FormatUtil.money(r.getOvernightSurcharge()))
                            .append(" • Trần ngày: ").append(r.getDailyCap() > 0 ? FormatUtil.money(r.getDailyCap()) : "Không giới hạn")
                            .append(" • Vé tháng: ").append(FormatUtil.money(r.getMonthlyPrice()))
                            .append("<br>");
                }
            }
            sb.append("</html>");
            pricingSummaryLabel.setText(sb.toString());
        }
    }
}
