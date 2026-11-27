package vn.edu.parking.util;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Các hàm định dạng và chuẩn hóa dữ liệu hiển thị tiếng Việt.
 */
public final class FormatUtil {
    private static final DateTimeFormatter DT_FMT = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss");
    private static final DateTimeFormatter SHORT_DT_FMT = DateTimeFormatter.ofPattern("dd/MM HH:mm");
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private FormatUtil() {
    }

    public static String normalizePlate(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.trim().replaceAll("[\\s.-]+", "").toUpperCase(Locale.ROOT);
    }

    public static boolean isValidPlate(String plate) {
        return plate != null && plate.matches("[A-Z0-9]{4,15}");
    }

    public static String money(long amount) {
        return String.format("%,d đ", amount).replace(',', '.');
    }

    public static String dateTime(LocalDateTime dt) {
        return dt == null ? "—" : dt.format(DT_FMT);
    }

    public static String shortDateTime(LocalDateTime dt) {
        return dt == null ? "—" : dt.format(SHORT_DT_FMT);
    }

    public static String date(LocalDate d) {
        return d == null ? "—" : d.format(DATE_FMT);
    }

    public static String duration(LocalDateTime from, LocalDateTime to) {
        if (from == null || to == null) {
            return "—";
        }
        long mins = Math.max(0, Duration.between(from, to).toMinutes());
        long days = mins / (24 * 60);
        long hours = (mins % (24 * 60)) / 60;
        long remMins = mins % 60;
        if (days > 0) {
            return days + " ngày " + hours + " giờ " + remMins + " phút";
        }
        if (hours > 0) {
            return hours + " giờ " + remMins + " phút";
        }
        return Math.max(1, remMins) + " phút";
    }

    /**
     * Trích xuất từ khóa tra cứu từ chuỗi nhập tay hoặc chuỗi quét trực tiếp từ mã QR vé xe.
     */
    public static String extractLookupKey(String raw) {
        if (raw == null) {
            return "";
        }
        String trimmed = raw.trim();
        if (trimmed.toUpperCase(Locale.ROOT).startsWith("SMARTPARKING|")
                || trimmed.toUpperCase(Locale.ROOT).startsWith("RECEIPT|")) {
            for (String part : trimmed.split("\\|")) {
                String up = part.trim().toUpperCase(Locale.ROOT);
                if (up.startsWith("TICKET=")) {
                    return up.substring("TICKET=".length()).trim();
                }
            }
            for (String part : trimmed.split("\\|")) {
                String up = part.trim().toUpperCase(Locale.ROOT);
                if (up.startsWith("PLATE=")) {
                    return up.substring("PLATE=".length()).trim();
                }
            }
        }
        return trimmed.toUpperCase(Locale.ROOT);
    }

    public static LocalDate parseDate(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String t = text.trim();
        try {
            return LocalDate.parse(t, DATE_FMT);
        } catch (Exception ignored) {
            try {
                return LocalDate.parse(t);
            } catch (Exception ex) {
                throw new IllegalArgumentException("Định dạng ngày không hợp lệ (hãy nhập dd/MM/yyyy, ví dụ: 18/11/2026).");
            }
        }
    }
}
