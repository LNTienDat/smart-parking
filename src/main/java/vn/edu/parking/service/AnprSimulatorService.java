package vn.edu.parking.service;

import vn.edu.parking.model.VehicleType;
import vn.edu.parking.util.FormatUtil;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Nhận diện biển số xe Việt Nam từ ảnh tải lên (Windows OCR + tiền xử lý ảnh + suy luận tên file)
 * và mô phỏng khung hình Camera ANPR tại cổng vào/ra.
 */
public class AnprSimulatorService {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Pattern STRICT_PLATE_PATTERN =
            Pattern.compile("(?<![A-Z0-9])([0-9]{2}[A-Z]{1,2}[0-9]?)[-_.\\s,]*([0-9]{3,5}(?:\\.[0-9]{2})?)(?![A-Z0-9])");
    private static final Pattern LENIENT_PLATE_PATTERN =
            Pattern.compile("(?<![A-Z0-9])([0-9OILZSBG]{2}[A-Z0-9]{1,3})[-_.\\s,+~]*([0-9OILZSBGDQ]{4,5}(?:\\.[0-9OILZSBGDQ]{2})?|[0-9OILZSBGDQ]{3}\\.[0-9OILZSBGDQ]{2})(?![A-Z0-9])");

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
     * Đọc biển số từ ảnh tải lên: ưu tiên OCR nội dung ảnh (kèm tiền xử lý và khoanh vùng biển số),
     * sau đó dự phòng trích xuất từ tên file nếu ảnh không đọc được chữ.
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
        if (!isWindowsOs()) {
            return null;
        }
        Path tempDir = null;
        try {
            tempDir = Files.createTempDirectory("smart_parking_anpr_");
            Map<String, BufferedImage> variants = new LinkedHashMap<>();
            Map<String, Rectangle> boxes = new LinkedHashMap<>();

            // 1. Khoanh vùng các ứng viên biển số sáng màu trên ảnh gốc
            List<Rectangle> regionBoxes = findPlateCandidateBoxes(rawImage);
            int idx = 0;
            for (Rectangle box : regionBoxes) {
                BufferedImage crop = rawImage.getSubimage(box.x, box.y, box.width, box.height);
                BufferedImage up = upscaleAndPad(crop, 480, 32);
                BufferedImage bin = toOtsuBinarizedWithPad(crop, 480, 32);
                String k1 = String.format("01_crop_%d_raw.png", idx);
                String k2 = String.format("02_crop_%d_bin.png", idx);
                variants.put(k1, up);
                boxes.put(k1, box);
                variants.put(k2, bin);
                boxes.put(k2, box);
                idx++;
            }

            // 2. Toàn ảnh phóng to + tương phản cao (cho ảnh chụp cận cảnh biển số)
            BufferedImage fullUp = upscaleAndPad(rawImage, 960, 36);
            BufferedImage fullBin = toOtsuBinarizedWithPad(rawImage, 960, 36);
            variants.put("03_full_raw.png", fullUp);
            boxes.put("03_full_raw.png", null);
            variants.put("04_full_bin.png", fullBin);
            boxes.put("04_full_bin.png", null);

            for (Map.Entry<String, BufferedImage> entry : variants.entrySet()) {
                ImageIO.write(entry.getValue(), "png", tempDir.resolve(entry.getKey()).toFile());
            }

            Map<String, String> ocrTexts = runWindowsOcrBatch(tempDir);
            // Ưu tiên khớp chuẩn tuyệt đối trước
            for (String key : variants.keySet()) {
                String text = ocrTexts.get(key);
                if (text == null || text.isBlank()) {
                    continue;
                }
                String strict = extractPlateFromText(text, false);
                if (!strict.isEmpty()) {
                    return new PlateCandidate(boxes.get(key), strict);
                }
            }
            // Sau đó thử phục hồi nhẹ lỗi ký tự OCR (chỉ áp dụng trên vùng cắt hoặc ảnh rõ)
            for (String key : variants.keySet()) {
                String text = ocrTexts.get(key);
                if (text == null || text.isBlank()) {
                    continue;
                }
                String repaired = extractPlateFromText(text, true);
                if (!repaired.isEmpty()) {
                    return new PlateCandidate(boxes.get(key), repaired);
                }
            }
        } catch (Exception ignored) {
            return null;
        } finally {
            deleteDirectoryQuietly(tempDir);
        }
        return null;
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

        // Tạo danh sách các chuỗi cần xét: từng dòng, cặp 2 dòng kề nhau, và toàn bộ
        String[] lines = normalized.split("\\R+");
        List<String> candidates = new ArrayList<>();
        for (int i = 0; i < lines.length; i++) {
            String l = lines[i].trim();
            if (!l.isEmpty()) {
                candidates.add(l);
                if (i + 1 < lines.length) {
                    String next = lines[i + 1].trim();
                    if (!next.isEmpty()) {
                        candidates.add(l + "-" + next);
                        candidates.add(l + next);
                    }
                }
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
        return formatPlateParts(prefix, digits);
    }

    private static String repairAndFormatPlate(String prefixRaw, String numRaw) {
        String p = prefixRaw.replaceAll("[^A-Z0-9]", "");
        String n = numRaw.replaceAll("[^A-Z0-9]", "");
        if (p.length() < 3 || p.length() > 5 || n.length() < 4 || n.length() > 5) {
            return "";
        }
        // Sửa vị trí [0..1] thành chữ số, vị trí [2] thành chữ cái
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
            case 'I', 'L' -> '1';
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
     * Tìm tối đa 3 vùng hình chữ nhật sáng màu có mật độ nét chữ ngang cao (ứng viên biển số xe).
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
                brightLowSat[y][x] = yv >= 135 && chroma <= 55;
            }
        }

        // Tính ảnh tích phân để chấm điểm nhanh các cửa sổ tỷ lệ biển số
        int[][] brightPref = new int[sh + 1][sw + 1];
        int[][] edgePref = new int[sh + 1][sw + 1];
        for (int y = 0; y < sh; y++) {
            int bRow = 0;
            int eRow = 0;
            for (int x = 0; x < sw; x++) {
                bRow += brightLowSat[y][x] ? 1 : 0;
                int dx = (x > 0) ? Math.abs(lum[y][x] - lum[y][x - 1]) : 0;
                eRow += (dx >= 32) ? 1 : 0;
                brightPref[y + 1][x + 1] = brightPref[y][x + 1] + bRow;
                edgePref[y + 1][x + 1] = edgePref[y][x + 1] + eRow;
            }
        }

        record ScoredBox(Rectangle rect, double score) {}
        List<ScoredBox> scored = new ArrayList<>();
        int[] widths = {sw / 6, sw / 4, sw / 3, sw / 2, (sw * 2) / 3};
        double[] aspects = {4.2, 3.0, 1.5}; // Biển dài ô tô (4.2, 3.0) và biển vuông (1.5)

        for (int bw : widths) {
            if (bw < 36) continue;
            for (double asp : aspects) {
                int bh = Math.max(14, (int) Math.round(bw / asp));
                if (bh >= sh - 4) continue;
                int stepX = Math.max(6, bw / 6);
                int stepY = Math.max(4, bh / 4);
                int area = bw * bh;
                for (int y = 0; y + bh <= sh; y += stepY) {
                    for (int x = 0; x + bw <= sw; x += stepX) {
                        int bCnt = rectSum(brightPref, x, y, bw, bh);
                        double brightRatio = (double) bCnt / area;
                        if (brightRatio < 0.35 || brightRatio > 0.90) continue;
                        int eCnt = rectSum(edgePref, x, y, bw, bh);
                        double edgeDensity = (double) eCnt / area;
                        if (edgeDensity < 0.04) continue;
                        double score = edgeDensity * Math.min(brightRatio, 0.72) * (1.0 - Math.abs(brightRatio - 0.58));
                        scored.add(new ScoredBox(new Rectangle(x, y, bw, bh), score));
                    }
                }
            }
        }

        scored.sort(Comparator.comparingDouble(ScoredBox::score).reversed());
        List<Rectangle> out = new ArrayList<>();
        for (ScoredBox sb : scored) {
            Rectangle r = sb.rect();
            // Quy đổi về tọa độ ảnh gốc + mở rộng biên 14%
            int padX = (int) Math.round(r.width * 0.14);
            int padY = (int) Math.round(r.height * 0.18);
            int sx = Math.max(0, (int) Math.floor((r.x - padX) / scale));
            int sy = Math.max(0, (int) Math.floor((r.y - padY) / scale));
            int ex = Math.min(src.getWidth(), (int) Math.ceil((r.x + r.width + padX) / scale));
            int ey = Math.min(src.getHeight(), (int) Math.ceil((r.y + r.height + padY) / scale));
            Rectangle orig = new Rectangle(sx, sy, Math.max(20, ex - sx), Math.max(12, ey - sy));
            boolean overlaps = false;
            for (Rectangle chosen : out) {
                Rectangle inter = chosen.intersection(orig);
                if (!inter.isEmpty() && (double) (inter.width * inter.height) / Math.min(chosen.width * chosen.height, orig.width * orig.height) > 0.45) {
                    overlaps = true;
                    break;
                }
            }
            if (!overlaps) {
                out.add(orig);
                if (out.size() >= 3) break;
            }
        }
        return out;
    }

    private static int rectSum(int[][] pref, int x, int y, int w, int h) {
        return pref[y + h][x + w] - pref[y][x + w] - pref[y + h][x] + pref[y][x];
    }

    private static BufferedImage upscaleAndPad(BufferedImage src, int minTargetWidth, int pad) {
        double factor = src.getWidth() < minTargetWidth
                ? Math.min(4.0, (double) minTargetWidth / src.getWidth())
                : 1.0;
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

    private static BufferedImage toOtsuBinarizedWithPad(BufferedImage src, int minTargetWidth, int pad) {
        BufferedImage up = upscaleAndPad(src, minTargetWidth, 0);
        int w = up.getWidth();
        int h = up.getHeight();
        int[] grays = new int[w * h];
        int[] hist = new int[256];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int rgb = up.getRGB(x, y);
                int lum = (((rgb >> 16) & 0xFF) * 30 + ((rgb >> 8) & 0xFF) * 59 + (rgb & 0xFF) * 11) / 100;
                grays[y * w + x] = lum;
                hist[lum]++;
            }
        }
        int total = w * h;
        double sum = 0;
        for (int i = 0; i < 256; i++) sum += i * hist[i];
        double sumB = 0;
        int wB = 0;
        double maxVar = -1;
        int threshold = 128;
        for (int t = 0; t < 256; t++) {
            wB += hist[t];
            if (wB == 0) continue;
            int wF = total - wB;
            if (wF == 0) break;
            sumB += t * hist[t];
            double mB = sumB / wB;
            double mF = (sum - sumB) / wF;
            double var = (double) wB * wF * (mB - mF) * (mB - mF);
            if (var > maxVar) {
                maxVar = var;
                threshold = t;
            }
        }

        BufferedImage out = new BufferedImage(w + pad * 2, h + pad * 2, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, out.getWidth(), out.getHeight());
        g.dispose();

        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int c = grays[y * w + x] >= threshold ? 0xFFFFFF : 0x000000;
                out.setRGB(x + pad, y + pad, c);
            }
        }
        return out;
    }

    private Map<String, String> runWindowsOcrBatch(Path dir) throws IOException, InterruptedException {
        Map<String, String> result = new LinkedHashMap<>();
        String psScript = """
                param([string]$TargetDir)
                Add-Type -AssemblyName System.Runtime.WindowsRuntime
                $asTaskGeneric = ([System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object {
                    $_.Name -eq 'AsTask' -and $_.GetParameters().Count -eq 1 -and $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation`1'
                })[0]
                function Await($WinRtTask, $ResultType) {
                    $asTask = $asTaskGeneric.MakeGenericMethod($ResultType)
                    $netTask = $asTask.Invoke($null, @($WinRtTask))
                    $netTask.Wait(-1) | Out-Null
                    $netTask.Result
                }
                [Windows.Storage.StorageFile, Windows.Storage, ContentType = WindowsRuntime] | Out-Null
                [Windows.Graphics.Imaging.BitmapDecoder, Windows.Graphics, ContentType = WindowsRuntime] | Out-Null
                [Windows.Graphics.Imaging.SoftwareBitmap, Windows.Graphics, ContentType = WindowsRuntime] | Out-Null
                [Windows.Media.Ocr.OcrEngine, Windows.Foundation, ContentType = WindowsRuntime] | Out-Null
                $ocr = [Windows.Media.Ocr.OcrEngine]::TryCreateFromUserProfileLanguages()
                if ($null -eq $ocr) {
                    $ocr = [Windows.Media.Ocr.OcrEngine]::TryCreateFromLanguage([Windows.Globalization.Language]::new('en-US'))
                }
                if ($null -eq $ocr) { exit 0 }
                Get-ChildItem -Path $TargetDir -Filter '*.png' | Sort-Object Name | ForEach-Object {
                    try {
                        $file = Await ([Windows.Storage.StorageFile]::GetFileFromPathAsync($_.FullName)) ([Windows.Storage.StorageFile])
                        $stream = Await ($file.OpenAsync([Windows.Storage.FileAccessMode]::Read)) ([Windows.Storage.Streams.IRandomAccessStream])
                        $decoder = Await ([Windows.Graphics.Imaging.BitmapDecoder]::CreateAsync($stream)) ([Windows.Graphics.Imaging.BitmapDecoder])
                        $bmp = Await ($decoder.GetSoftwareBitmapAsync()) ([Windows.Graphics.Imaging.SoftwareBitmap])
                        $res = Await ($ocr.RecognizeAsync($bmp)) ([Windows.Media.Ocr.OcrResult])
                        Write-Output ('<<<FILE:' + $_.Name + '>>>')
                        foreach ($ln in $res.Lines) { Write-Output $ln.Text }
                        Write-Output '<<<END>>>'
                        $stream.Dispose()
                    } catch {}
                }
                """;
        Path scriptFile = dir.resolve("_ocr_batch.ps1");
        Files.writeString(scriptFile, psScript, StandardCharsets.UTF_8);

        ProcessBuilder pb = new ProcessBuilder(
                "powershell.exe",
                "-NoProfile",
                "-NonInteractive",
                "-ExecutionPolicy", "Bypass",
                "-File", scriptFile.toAbsolutePath().toString(),
                "-TargetDir", dir.toAbsolutePath().toString()
        );
        pb.redirectErrorStream(true);
        Process proc = pb.start();
        String currentKey = null;
        StringBuilder buf = new StringBuilder();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(proc.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) {
                if (line.startsWith("<<<FILE:") && line.endsWith(">>>")) {
                    currentKey = line.substring(8, line.length() - 3);
                    buf.setLength(0);
                } else if (line.equals("<<<END>>>")) {
                    if (currentKey != null) {
                        result.put(currentKey, buf.toString());
                    }
                    currentKey = null;
                } else if (currentKey != null) {
                    if (buf.length() > 0) buf.append('\n');
                    buf.append(line);
                }
            }
        }
        proc.waitFor(8, TimeUnit.SECONDS);
        return result;
    }

    private static boolean isWindowsOs() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }

    private static void deleteDirectoryQuietly(Path dir) {
        if (dir == null) return;
        try (var stream = Files.walk(dir)) {
            stream.sorted(Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {
                }
            });
        } catch (IOException ignored) {
        }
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

        // Khung xanh lá nhận diện vùng biển số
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
