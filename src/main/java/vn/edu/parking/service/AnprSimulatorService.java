package vn.edu.parking.service;

import net.sourceforge.tess4j.ITessAPI;
import net.sourceforge.tess4j.Tesseract;
import vn.edu.parking.model.VehicleType;
import vn.edu.parking.util.FormatUtil;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Nhận diện biển số xe Việt Nam từ ảnh tải lên (Tesseract OCR + tiền xử lý thích nghi cục bộ + suy luận tên file)
 * và mô phỏng khung hình Camera ANPR tại cổng vào/ra.
 */
public class AnprSimulatorService {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Pattern STRICT_PLATE_PATTERN =
            Pattern.compile("(?<![A-Z0-9])([0-9]{2}[A-Z]{1,2}[0-9]??)[-_.\\s,]*([0-9]{3}\\.[0-9]{2}|[0-9]{4,5})(?![A-Z0-9])");
    private static final Pattern LENIENT_PLATE_PATTERN =
            Pattern.compile("(?<![A-Z0-9])([0-9OILZSBG]{2}[A-Z0-9]{1,3})[-_.\\s,+~]*([0-9OILZSBGDQ]{4,5}(?:\\.[0-9OILZSBGDQ]{2})?|[0-9OILZSBGDQ]{3}\\.[0-9OILZSBGDQ]{2})(?![A-Z0-9])");

    private static volatile Path cachedTessDataDir;

    private static final String[] SAMPLE_MOTORBIKE_PLATES = {
            "59A1-684.21", "59P2-345.67", "29E1-779.12", "43C1-204.55", "51N3-918.04", "60B2-512.39"
    };
    private static final String[] SAMPLE_CAR_PLATES = {
            "51H-886.99", "30G-452.18", "43A-719.05", "51K-369.88", "29A-904.26", "60A-551.12"
    };

    public record CameraCapture(String detectedPlate, VehicleType suggestedType, BufferedImage frameImage, String sourceLabel) {
    }

    private record PlateCandidate(Rectangle box, String resultKey) {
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

    /**
     * Đọc biển số từ ảnh tải lên: ưu tiên OCR nội dung ảnh bằng Tesseract kèm tiền xử lý thích nghi cục bộ,
     * khoanh vùng biển số và thử góc nghiêng; dự phòng trích xuất từ tên file nếu ảnh không có chữ rõ.
     */
    public CameraCapture analyzeUploadedImage(File imageFile, BufferedImage rawImage) {
        String detected = "";
        Rectangle detectedBoxInRaw = null;

        if (rawImage != null) {
            PlateCandidate ocrHit = detectPlateFromImagePixels(rawImage);
            if (ocrHit != null && ocrHit.resultKey() != null && !ocrHit.resultKey().isBlank()) {
                detected = ocrHit.resultKey();
                detectedBoxInRaw = ocrHit.box();
            }
        }

        if (detected.isEmpty() && imageFile != null) {
            String nameUpper = imageFile.getName().toUpperCase(Locale.ROOT);
            detected = extractPlateFromText(nameUpper, false);
        }

        VehicleType guessedType = guessVehicleType(detected);

        int w = 420;
        int h = 190;
        BufferedImage frame = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = frame.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(new Color(15, 23, 42));
        g.fillRect(0, 0, w, h);

        Rectangle hudBox = new Rectangle(122, 98, 176, 50);
        if (rawImage != null) {
            double scale = Math.min((double) w / rawImage.getWidth(), (double) h / rawImage.getHeight());
            int dw = (int) Math.round(rawImage.getWidth() * scale);
            int dh = (int) Math.round(rawImage.getHeight() * scale);
            int ox = (w - dw) / 2;
            int oy = (h - dh) / 2;
            g.drawImage(rawImage, ox, oy, dw, dh, null);
            if (detectedBoxInRaw != null) {
                int bx = ox + (int) Math.round(detectedBoxInRaw.x * scale);
                int by = oy + (int) Math.round(detectedBoxInRaw.y * scale);
                int bw = Math.max(60, (int) Math.round(detectedBoxInRaw.width * scale));
                int bh = Math.max(28, (int) Math.round(detectedBoxInRaw.height * scale));
                hudBox = new Rectangle(Math.max(8, bx), Math.max(30, by), Math.min(w - 16, bw), Math.min(h - 56, bh));
            }
        }

        drawCameraHud(g, w, h, detected.isEmpty() ? "CHƯA RÕ BIỂN SỐ" : detected, "CAM-UPLOAD [ANPR]", hudBox);
        g.dispose();
        String label = imageFile != null ? imageFile.getName() : "CAM-UPLOAD";
        return new CameraCapture(detected, guessedType, frame, label);
    }

    private PlateCandidate detectPlateFromImagePixels(BufferedImage rawImage) {
        try {
            Path tessDir = ensureTessDataDir();
            if (tessDir == null) {
                return null;
            }
            Tesseract tess = new Tesseract();
            tess.setDatapath(tessDir.toAbsolutePath().toString());
            tess.setLanguage("eng");
            tess.setVariable("tessedit_char_whitelist", "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ-.");
            tess.setVariable("user_defined_dpi", "300");

            // Danh sách ứng viên cần thử theo thứ tự ưu tiên:
            // 1. Ảnh gốc trực tiếp & tăng tương phản nhẹ (nhanh và chuẩn nhất cho ảnh rõ biển)
            List<Map.Entry<Rectangle, BufferedImage>> attempts = new ArrayList<>();
            attempts.add(Map.entry(new Rectangle(0, 0, 0, 0), rawImage));
            attempts.add(Map.entry(new Rectangle(0, 0, 0, 0), upscaleAndPad(rawImage, 700, 24)));
            attempts.add(Map.entry(new Rectangle(0, 0, 0, 0), toContrastGrayWithPad(rawImage, 700, 24)));

            // 2. Các vùng khoanh vùng biển số (tối ưu cho ảnh xe chụp xa, biển 2 dòng vuông hoặc biển nghiêng/bóng)
            List<Rectangle> regionBoxes = findPlateCandidateBoxes(rawImage);
            for (Rectangle box : regionBoxes) {
                BufferedImage crop = rawImage.getSubimage(box.x, box.y, box.width, box.height);
                attempts.add(Map.entry(box, upscaleAndPad(crop, 420, 24)));
                attempts.add(Map.entry(box, toContrastGrayWithPad(crop, 420, 24)));
            }
            for (Rectangle box : regionBoxes) {
                BufferedImage crop = rawImage.getSubimage(box.x, box.y, box.width, box.height);
                attempts.add(Map.entry(box, toAdaptiveBinaryWithPad(crop, 420, 24, 12)));
                attempts.add(Map.entry(box, toContrastGrayWithPad(rotateImage(crop, -5), 420, 24)));
                attempts.add(Map.entry(box, toContrastGrayWithPad(rotateImage(crop, 5), 420, 24)));
            }
            attempts.add(Map.entry(new Rectangle(0, 0, 0, 0), toAdaptiveBinaryWithPad(rawImage, 700, 24, 14)));

            // Pass 1: Strict match với PSM_SINGLE_BLOCK (6) hoặc PSM_SPARSE_TEXT (11)
            List<String> lenientTexts = new ArrayList<>();
            List<Rectangle> lenientBoxes = new ArrayList<>();
            for (int i = 0; i < attempts.size(); i++) {
                Map.Entry<Rectangle, BufferedImage> attempt = attempts.get(i);
                Rectangle box = attempt.getKey().width > 0 ? attempt.getKey() : null;
                int psm = (box == null && i >= attempts.size() - 2)
                        ? ITessAPI.TessPageSegMode.PSM_SPARSE_TEXT
                        : ITessAPI.TessPageSegMode.PSM_SINGLE_BLOCK;
                tess.setPageSegMode(psm);
                String text = safeDoOcr(tess, attempt.getValue());
                if (!text.isBlank()) {
                    String strict = extractPlateFromText(text, false);
                    if (!strict.isEmpty()) {
                        return new PlateCandidate(box, strict);
                    }
                    lenientTexts.add(text);
                    lenientBoxes.add(box);
                }
                if (box == null) {
                    // Thử thêm PSM_SINGLE_BLOCK cho toàn ảnh chụp cận
                    tess.setPageSegMode(ITessAPI.TessPageSegMode.PSM_SINGLE_BLOCK);
                    String textBlock = safeDoOcr(tess, attempt.getValue());
                    if (!textBlock.isBlank()) {
                        String strict = extractPlateFromText(textBlock, false);
                        if (!strict.isEmpty()) {
                            return new PlateCandidate(null, strict);
                        }
                        lenientTexts.add(textBlock);
                        lenientBoxes.add(null);
                    }
                }
            }

            // Pass 2: Phục hồi lỗi ký tự nhẹ (ví dụ 184->18A, 59Al->59A1)
            for (int i = 0; i < lenientTexts.size(); i++) {
                String repaired = extractPlateFromText(lenientTexts.get(i), true);
                if (!repaired.isEmpty()) {
                    return new PlateCandidate(lenientBoxes.get(i), repaired);
                }
            }
        } catch (Throwable ignored) {
            return null;
        }
        return null;
    }

    private static String safeDoOcr(Tesseract tess, BufferedImage img) {
        try {
            String out = tess.doOCR(img);
            return out != null ? out : "";
        } catch (Throwable e) {
            return "";
        }
    }

    private static Path ensureTessDataDir() {
        Path existing = cachedTessDataDir;
        if (existing != null && Files.isRegularFile(existing.resolve("eng.traineddata"))) {
            return existing;
        }
        synchronized (AnprSimulatorService.class) {
            if (cachedTessDataDir != null && Files.isRegularFile(cachedTessDataDir.resolve("eng.traineddata"))) {
                return cachedTessDataDir;
            }
            try (InputStream is = AnprSimulatorService.class.getResourceAsStream("/tessdata/eng.traineddata")) {
                if (is == null) {
                    Path localRes = Path.of("src", "main", "resources", "tessdata", "eng.traineddata");
                    if (Files.isRegularFile(localRes)) {
                        cachedTessDataDir = localRes.getParent();
                        return cachedTessDataDir;
                    }
                    return null;
                }
                Path dir = Files.createTempDirectory("smart_parking_tessdata_");
                Path dest = dir.resolve("eng.traineddata");
                Files.copy(is, dest, StandardCopyOption.REPLACE_EXISTING);
                dir.toFile().deleteOnExit();
                dest.toFile().deleteOnExit();
                cachedTessDataDir = dir;
                return dir;
            } catch (Exception e) {
                return null;
            }
        }
    }

    /**
     * Trích xuất và chuẩn hóa biển số Việt Nam từ văn bản OCR (hỗ trợ cả biển 1 dòng và 2 dòng).
     */
    public static String extractPlateFromText(String rawText, boolean allowCharRepair) {
        if (rawText == null || rawText.isBlank()) {
            return "";
        }
        String normalized = rawText.toUpperCase(Locale.ROOT)
                .replace('–', '-')
                .replace('—', '-')
                .replace('_', '-');

        String[] rawLines = normalized.split("\\R+");
        List<String> nonEmptyLines = new ArrayList<>();
        for (String rl : rawLines) {
            String t = rl.trim();
            if (!t.isEmpty()) {
                nonEmptyLines.add(t);
            }
        }
        List<String> candidates = new ArrayList<>();
        for (int i = 0; i < nonEmptyLines.size(); i++) {
            String l = nonEmptyLines.get(i);
            candidates.add(l);
            String lCompact = l.replaceAll("\\s+", "");
            candidates.add(lCompact);
            if (i + 1 < nonEmptyLines.size()) {
                String nCompact = nonEmptyLines.get(i + 1).replaceAll("\\s+", "");
                candidates.add(lCompact + "-" + nCompact);
                candidates.add(lCompact + nCompact);
            }
        }
        candidates.add(normalized.replaceAll("\\s+", " "));

        for (String cand : candidates) {
            Matcher m = STRICT_PLATE_PATTERN.matcher(cand);
            while (m.find()) {
                String formatted = formatStrictMatch(m.group(1), m.group(2));
                if (!formatted.isEmpty()) {
                    return formatted;
                }
            }
        }

        if (allowCharRepair) {
            for (String cand : candidates) {
                Matcher m = LENIENT_PLATE_PATTERN.matcher(cand);
                while (m.find()) {
                    String formatted = repairAndFormatPlate(m.group(1), m.group(2));
                    if (!formatted.isEmpty()) {
                        return formatted;
                    }
                }
            }
        }
        return "";
    }

    private static String formatStrictMatch(String prefixRaw, String numRaw) {
        String prefix = prefixRaw.replaceAll("[^A-Z0-9]", "");
        String digits = numRaw.replaceAll("[^0-9]", "");
        if (prefix.length() < 3 || prefix.length() > 5 || digits.length() < 4 || digits.length() > 5) {
            return "";
        }
        if (prefix.startsWith("SP") || digits.startsWith("202")) {
            return "";
        }
        if (prefix.length() == 4 && Character.isLetter(prefix.charAt(3))) {
            String twoLetters = prefix.substring(2, 4);
            if (!twoLetters.equals("LD") && !twoLetters.equals("KT") && !twoLetters.equals("NG")
                    && !twoLetters.equals("NN") && !twoLetters.equals("DA") && !twoLetters.equals("HC")) {
                return "";
            }
        }
        return formatPlateParts(prefix, digits);
    }

    private static String repairAndFormatPlate(String prefixRaw, String numRaw) {
        String p = prefixRaw.replaceAll("[^A-Z0-9]", "");
        String n = numRaw.replaceAll("[^A-Z0-9]", "");
        if (p.length() < 3 || p.length() > 5 || n.length() < 4 || n.length() > 5) {
            return "";
        }
        char[] pc = p.toCharArray();
        pc[0] = toDigitChar(pc[0]);
        pc[1] = toDigitChar(pc[1]);
        pc[2] = toLetterChar(pc[2]);
        if (!Character.isDigit(pc[0]) || !Character.isDigit(pc[1]) || !Character.isLetter(pc[2])) {
            return "";
        }
        if (pc.length == 4) {
            String twoLetters = "" + pc[2] + pc[3];
            if (!twoLetters.equals("LD") && !twoLetters.equals("KT") && !twoLetters.equals("NG") && !twoLetters.equals("NN")) {
                pc[3] = toDigitChar(pc[3]);
            }
            if (!Character.isLetterOrDigit(pc[3])) {
                return "";
            }
        }
        if (pc.length == 5) {
            pc[3] = toLetterChar(pc[3]);
            pc[4] = toDigitChar(pc[4]);
            if (!Character.isLetter(pc[3]) || !Character.isDigit(pc[4])) {
                return "";
            }
        }

        char[] nc = n.toCharArray();
        for (int i = 0; i < nc.length; i++) {
            nc[i] = toDigitChar(nc[i]);
            if (!Character.isDigit(nc[i])) {
                return "";
            }
        }
        String digits = new String(nc);
        if (digits.startsWith("202")) {
            return "";
        }
        return formatPlateParts(new String(pc), digits);
    }

    private static String formatPlateParts(String prefix, String digits) {
        String numFormatted = digits.length() == 5
                ? digits.substring(0, 3) + "." + digits.substring(3)
                : digits;
        return FormatUtil.normalizePlate(prefix + "-" + numFormatted);
    }

    private static char toDigitChar(char c) {
        return switch (c) {
            case 'O', 'D', 'Q' -> '0';
            case 'I', 'L', 'T' -> '1';
            case 'Z' -> '2';
            case 'A' -> '4';
            case 'S' -> '5';
            case 'G' -> '6';
            case 'B' -> '8';
            default -> c;
        };
    }

    private static char toLetterChar(char c) {
        return switch (c) {
            case '0' -> 'O';
            case '1' -> 'I';
            case '2' -> 'Z';
            case '4' -> 'A';
            case '5' -> 'S';
            case '6' -> 'G';
            case '8' -> 'B';
            default -> c;
        };
    }

    /**
     * Tìm tối đa 4 vùng hình chữ nhật sáng màu có mật độ nét chữ ngang cao (cả biển dài lẫn biển vuông 2 dòng).
     */
    private List<Rectangle> findPlateCandidateBoxes(BufferedImage src) {
        int sw = Math.min(320, src.getWidth());
        double scale = (double) sw / src.getWidth();
        int sh = Math.max(40, (int) Math.round(src.getHeight() * scale));

        BufferedImage small = new BufferedImage(sw, sh, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = small.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(src, 0, 0, sw, sh, null);
        g.dispose();

        int[][] lum = new int[sh][sw];
        boolean[][] brightLowSat = new boolean[sh][sw];
        for (int y = 0; y < sh; y++) {
            for (int x = 0; x < sw; x++) {
                int rgb = small.getRGB(x, y);
                int r = (rgb >> 16) & 0xFF;
                int gr = (rgb >> 8) & 0xFF;
                int b = rgb & 0xFF;
                int yv = (r + gr + b) / 3;
                int chroma = Math.max(r, Math.max(gr, b)) - Math.min(r, Math.min(gr, b));
                lum[y][x] = yv;
                brightLowSat[y][x] = yv >= 115 && chroma <= 65;
            }
        }

        int[][] brightPref = new int[sh + 1][sw + 1];
        int[][] edgePref = new int[sh + 1][sw + 1];
        for (int y = 0; y < sh; y++) {
            int bRow = 0;
            int eRow = 0;
            for (int x = 0; x < sw; x++) {
                bRow += brightLowSat[y][x] ? 1 : 0;
                int dx = (x > 0) ? Math.abs(lum[y][x] - lum[y][x - 1]) : 0;
                eRow += (dx >= 28) ? 1 : 0;
                brightPref[y + 1][x + 1] = brightPref[y][x + 1] + bRow;
                edgePref[y + 1][x + 1] = edgePref[y][x + 1] + eRow;
            }
        }

        record ScoredBox(Rectangle rect, double score) {}
        List<ScoredBox> scored = new ArrayList<>();
        int[] widths = {sw / 6, sw / 4, sw / 3, sw / 2, (sw * 2) / 3};
        double[] aspects = {4.2, 2.8, 1.8, 1.35};

        for (int bw : widths) {
            if (bw < 34) continue;
            for (double asp : aspects) {
                int bh = Math.max(14, (int) Math.round(bw / asp));
                if (bh >= sh - 2) continue;
                int stepX = Math.max(6, bw / 6);
                int stepY = Math.max(4, bh / 5);
                int area = bw * bh;
                for (int y = 0; y + bh <= sh; y += stepY) {
                    for (int x = 0; x + bw <= sw; x += stepX) {
                        int bCnt = rectSum(brightPref, x, y, bw, bh);
                        double brightRatio = (double) bCnt / area;
                        if (brightRatio < 0.30 || brightRatio > 0.92) continue;
                        int eCnt = rectSum(edgePref, x, y, bw, bh);
                        double edgeDensity = (double) eCnt / area;
                        if (edgeDensity < 0.035) continue;
                        double score = edgeDensity * Math.min(brightRatio, 0.72) * (1.0 - Math.abs(brightRatio - 0.56));
                        scored.add(new ScoredBox(new Rectangle(x, y, bw, bh), score));
                    }
                }
            }
        }

        scored.sort(Comparator.comparingDouble(ScoredBox::score).reversed());
        List<Rectangle> out = new ArrayList<>();

        // Ư tiên thêm các vùng liên thông màu sáng (biển số trắng/xám nguyên khối, giữ đủ cả 2 dòng)
        for (Rectangle blob : findBrightConnectedPlates(brightLowSat, sw, sh, scale, src.getWidth(), src.getHeight())) {
            out.add(blob);
            if (out.size() >= 3) break;
        }

        for (ScoredBox sb : scored) {
            Rectangle r = sb.rect();
            int padX = (int) Math.round(r.width * 0.14);
            int padY = (int) Math.round(r.height * 0.16);
            int sx = Math.max(0, (int) Math.floor((r.x - padX) / scale));
            int sy = Math.max(0, (int) Math.floor((r.y - padY) / scale));
            int ex = Math.min(src.getWidth(), (int) Math.ceil((r.x + r.width + padX) / scale));
            int ey = Math.min(src.getHeight(), (int) Math.ceil((r.y + r.height + padY) / scale));
            Rectangle orig = new Rectangle(sx, sy, Math.max(20, ex - sx), Math.max(12, ey - sy));
            boolean overlaps = false;
            for (Rectangle chosen : out) {
                Rectangle inter = chosen.intersection(orig);
                if (!inter.isEmpty()) {
                    double interArea = (double) inter.width * inter.height;
                    double minArea = Math.min((double) chosen.width * chosen.height, (double) orig.width * orig.height);
                    if (interArea / minArea > 0.65 && Math.abs(chosen.height - orig.height) < orig.height * 0.35) {
                        overlaps = true;
                        break;
                    }
                }
            }
            if (!overlaps) {
                out.add(orig);
                if (out.size() >= 6) break;
            }
        }
        return out;
    }

    private List<Rectangle> findBrightConnectedPlates(boolean[][] bright, int sw, int sh, double scale, int origW, int origH) {
        boolean[][] visited = new boolean[sh][sw];
        record BlobBox(Rectangle rect, int area) {}
        List<BlobBox> blobs = new ArrayList<>();
        int[] qx = new int[sw * sh];
        int[] qy = new int[sw * sh];
        for (int y = 0; y < sh; y++) {
            for (int x = 0; x < sw; x++) {
                if (!bright[y][x] || visited[y][x]) continue;
                int head = 0, tail = 0;
                qx[tail] = x;
                qy[tail] = y;
                tail++;
                visited[y][x] = true;
                int minX = x, maxX = x, minY = y, maxY = y;
                while (head < tail) {
                    int cx = qx[head];
                    int cy = qy[head];
                    head++;
                    if (cx < minX) minX = cx;
                    if (cx > maxX) maxX = cx;
                    if (cy < minY) minY = cy;
                    if (cy > maxY) maxY = cy;
                    if (cx + 1 < sw && bright[cy][cx + 1] && !visited[cy][cx + 1]) { visited[cy][cx + 1] = true; qx[tail] = cx + 1; qy[tail] = cy; tail++; }
                    if (cx - 1 >= 0 && bright[cy][cx - 1] && !visited[cy][cx - 1]) { visited[cy][cx - 1] = true; qx[tail] = cx - 1; qy[tail] = cy; tail++; }
                    if (cy + 1 < sh && bright[cy + 1][cx] && !visited[cy + 1][cx]) { visited[cy + 1][cx] = true; qx[tail] = cx; qy[tail] = cy + 1; tail++; }
                    if (cy - 1 >= 0 && bright[cy - 1][cx] && !visited[cy - 1][cx]) { visited[cy - 1][cx] = true; qx[tail] = cx; qy[tail] = cy - 1; tail++; }
                }
                int bw = maxX - minX + 1;
                int bh = maxY - minY + 1;
                double asp = (double) bw / bh;
                if (bw >= sw / 6 && bh >= 14 && asp >= 0.9 && asp <= 5.5 && tail >= (sw * sh) / 60) {
                    // Cắt sát vào bên trong vùng biển số sáng màu để tránh dính viền đen xung quanh
                    int insetX = Math.max(1, bw / 40);
                    int insetY = Math.max(1, bh / 30);
                    int sx = Math.max(0, (int) Math.ceil((minX + insetX) / scale));
                    int sy = Math.max(0, (int) Math.ceil((minY + insetY) / scale));
                    int ex = Math.min(origW, (int) Math.floor((maxX - insetX) / scale));
                    int ey = Math.min(origH, (int) Math.floor((maxY - insetY) / scale));
                    if (ex - sx >= 20 && ey - sy >= 12) {
                        blobs.add(new BlobBox(new Rectangle(sx, sy, ex - sx, ey - sy), tail));
                    }
                }
            }
        }
        blobs.sort(Comparator.comparingInt(BlobBox::area).reversed());
        List<Rectangle> res = new ArrayList<>();
        for (BlobBox b : blobs) res.add(b.rect());
        return res;
    }

    private static BufferedImage upscaleAndPad(BufferedImage src, int minTargetWidth, int pad) {
        double factor = src.getWidth() < minTargetWidth
                ? Math.min(3.5, (double) minTargetWidth / src.getWidth())
                : (src.getWidth() > 1400 ? 1200.0 / src.getWidth() : 1.0);
        int dw = Math.max(1, (int) Math.round(src.getWidth() * factor));
        int dh = Math.max(1, (int) Math.round(src.getHeight() * factor));

        BufferedImage out = new BufferedImage(dw + pad * 2, dh + pad * 2, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, out.getWidth(), out.getHeight());
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.drawImage(src, pad, pad, dw, dh, null);
        g.dispose();
        return out;
    }

    private static int rectSum(int[][] pref, int x, int y, int w, int h) {
        return pref[y + h][x + w] - pref[y][x + w] - pref[y + h][x] + pref[y][x];
    }

    private static BufferedImage rotateImage(BufferedImage src, double degrees) {
        double rad = Math.toRadians(degrees);
        int w = src.getWidth();
        int h = src.getHeight();
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, w, h);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.rotate(rad, w / 2.0, h / 2.0);
        g.drawImage(src, 0, 0, null);
        g.dispose();
        return out;
    }

    private static BufferedImage toContrastGrayWithPad(BufferedImage src, int targetWidth, int pad) {
        double factor = src.getWidth() < targetWidth
                ? Math.min(3.5, (double) targetWidth / src.getWidth())
                : (src.getWidth() > 1400 ? 1200.0 / src.getWidth() : 1.0);
        int dw = Math.max(1, (int) Math.round(src.getWidth() * factor));
        int dh = Math.max(1, (int) Math.round(src.getHeight() * factor));

        BufferedImage scaled = new BufferedImage(dw, dh, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = scaled.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.drawImage(src, 0, 0, dw, dh, null);
        g.dispose();

        int minL = 255;
        int maxL = 0;
        int[] lum = new int[dw * dh];
        for (int y = 0; y < dh; y++) {
            for (int x = 0; x < dw; x++) {
                int rgb = scaled.getRGB(x, y);
                int l = (((rgb >> 16) & 0xFF) * 30 + ((rgb >> 8) & 0xFF) * 59 + (rgb & 0xFF) * 11) / 100;
                lum[y * dw + x] = l;
                if (l < minL) minL = l;
                if (l > maxL) maxL = l;
            }
        }
        int span = Math.max(1, maxL - minL);
        BufferedImage out = new BufferedImage(dw + pad * 2, dh + pad * 2, BufferedImage.TYPE_INT_RGB);
        Graphics2D go = out.createGraphics();
        go.setColor(Color.WHITE);
        go.fillRect(0, 0, out.getWidth(), out.getHeight());
        go.dispose();
        for (int y = 0; y < dh; y++) {
            for (int x = 0; x < dw; x++) {
                int v = Math.min(255, Math.max(0, (lum[y * dw + x] - minL) * 255 / span));
                out.setRGB(x + pad, y + pad, (v << 16) | (v << 8) | v);
            }
        }
        return out;
    }

    /**
     * Ngưỡng hóa thích nghi theo trung bình cục bộ (Integral Image) để giữ nét chữ rõ ngay cả khi biển số bị tối góc.
     */
    private static BufferedImage toAdaptiveBinaryWithPad(BufferedImage src, int targetWidth, int pad, int cBias) {
        BufferedImage gray = toContrastGrayWithPad(src, targetWidth, 0);
        int w = gray.getWidth();
        int h = gray.getHeight();
        int[][] pref = new int[h + 1][w + 1];
        int[][] pix = new int[h][w];
        for (int y = 0; y < h; y++) {
            int row = 0;
            for (int x = 0; x < w; x++) {
                int v = gray.getRGB(x, y) & 0xFF;
                pix[y][x] = v;
                row += v;
                pref[y + 1][x + 1] = pref[y][x + 1] + row;
            }
        }
        int r = Math.max(12, Math.min(w, h) / 6);
        BufferedImage out = new BufferedImage(w + pad * 2, h + pad * 2, BufferedImage.TYPE_INT_RGB);
        Graphics2D go = out.createGraphics();
        go.setColor(Color.WHITE);
        go.fillRect(0, 0, out.getWidth(), out.getHeight());
        go.dispose();

        for (int y = 0; y < h; y++) {
            int y1 = Math.max(0, y - r);
            int y2 = Math.min(h - 1, y + r);
            for (int x = 0; x < w; x++) {
                int x1 = Math.max(0, x - r);
                int x2 = Math.min(w - 1, x + r);
                int area = (x2 - x1 + 1) * (y2 - y1 + 1);
                int sum = pref[y2 + 1][x2 + 1] - pref[y1][x2 + 1] - pref[y2 + 1][x1] + pref[y1][x1];
                int mean = sum / area;
                out.setRGB(x + pad, y + pad, pix[y][x] < mean - cBias ? 0x000000 : 0xFFFFFF);
            }
        }
        return out;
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

    private VehicleType guessVehicleType(String plate) {
        if (plate != null && plate.matches("^[0-9]{2}[A-Z]-[0-9]{3}.*")) {
            return VehicleType.CAR;
        }
        return VehicleType.MOTORBIKE;
    }
}
