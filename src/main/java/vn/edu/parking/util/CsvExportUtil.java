package vn.edu.parking.util;

import vn.edu.parking.model.ParkingSession;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Xuất danh sách lịch sử và doanh thu ra file CSV chuẩn UTF-8 (có BOM tương thích Excel).
 */
public final class CsvExportUtil {
    private CsvExportUtil() {
    }

    public static void exportSessions(List<ParkingSession> sessions, File file) throws IOException {
        try (FileOutputStream fos = new FileOutputStream(file);
             OutputStreamWriter osw = new OutputStreamWriter(fos, StandardCharsets.UTF_8);
             BufferedWriter writer = new BufferedWriter(osw)) {
            writer.write('\uFEFF');
            writer.write("ID,Mã vé,Biển số,Loại xe,Vị trí,Khu vực,Giờ vào,Giờ ra,Loại lượt,Phương thức TT,Phí (VNĐ),Trạng thái,NV nhận,NV trả");
            writer.newLine();
            for (ParkingSession s : sessions) {
                writer.write(String.join(",",
                        String.valueOf(s.getId()),
                        csv(s.getTicketCode()),
                        csv(s.getPlate()),
                        csv(s.getVehicleType() != null ? s.getVehicleType().getLabel() : ""),
                        csv(s.getSpotCode()),
                        csv(s.getZone()),
                        csv(FormatUtil.dateTime(s.getCheckin())),
                        csv(FormatUtil.dateTime(s.getCheckout())),
                        csv(s.isMonthlyPass() ? "Vé tháng" : "Vé lượt"),
                        csv(s.getPaymentMethod()),
                        String.valueOf(s.getFee()),
                        csv(s.isParked() ? "Đang gửi" : "Đã lấy"),
                        csv(s.getOperatorIn()),
                        csv(s.getOperatorOut())
                ));
                writer.newLine();
            }
        }
    }

    private static String csv(String value) {
        if (value == null) {
            return "\"\"";
        }
        String leading = value.stripLeading();
        if (!leading.isEmpty() && "=+-@".indexOf(leading.charAt(0)) >= 0) value = "'" + value;
        String escaped = value.replace("\"", "\"\"");
        return "\"" + escaped + "\"";
    }
}
