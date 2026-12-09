package vn.edu.parking;

import org.junit.jupiter.api.Test;
import vn.edu.parking.model.VehicleType;
import vn.edu.parking.service.AnprSimulatorService;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;

import static org.junit.jupiter.api.Assertions.*;

class AnprServiceTest {
    private final AnprSimulatorService anpr = new AnprSimulatorService();

    @Test
    void detectsSingleLineCarPlateFromImagePixelsIgnoringFilename() {
        BufferedImage img = new BufferedImage(600, 260, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(new Color(20, 20, 25));
        g.fillRect(0, 0, 600, 260);
        g.setColor(Color.WHITE);
        g.fillRoundRect(110, 80, 380, 100, 14, 14);
        g.setColor(Color.BLACK);
        g.setFont(new Font("SansSerif", Font.BOLD, 56));
        g.drawString("18A-410.83", 145, 150);
        g.dispose();

        AnprSimulatorService.CameraCapture cap = anpr.analyzeUploadedImage(new File("random_upload_01.png"), img);
        assertEquals("18A-410.83", cap.detectedPlate());
        assertEquals(VehicleType.CAR, cap.suggestedType());
    }

    @Test
    void detectsTwoLineMotorbikePlateFromImagePixels() {
        BufferedImage img = new BufferedImage(460, 320, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(new Color(45, 55, 72));
        g.fillRect(0, 0, 460, 320);
        g.setColor(Color.WHITE);
        g.fillRoundRect(110, 50, 240, 210, 18, 18);
        g.setColor(Color.BLACK);
        g.setFont(new Font("SansSerif", Font.BOLD, 52));
        g.drawString("59A1", 160, 130);
        g.drawString("684.21", 140, 215);
        g.dispose();

        AnprSimulatorService.CameraCapture cap = anpr.analyzeUploadedImage(new File("xe_may.png"), img);
        assertEquals("59A1-684.21", cap.detectedPlate());
        assertEquals(VehicleType.MOTORBIKE, cap.suggestedType());
    }

    @Test
    void fallsBackToFilenameWhenImageHasNoText() {
        BufferedImage blank = new BufferedImage(200, 100, BufferedImage.TYPE_INT_RGB);
        AnprSimulatorService.CameraCapture cap = anpr.analyzeUploadedImage(new File("51H-886.99.png"), blank);
        assertEquals("51H-886.99", cap.detectedPlate());
        assertEquals(VehicleType.CAR, cap.suggestedType());
    }

    @Test
    void repairsCommonOcrCharacterConfusionsOnPlateTokens() {
        assertEquals("18A-410.83", AnprSimulatorService.extractPlateFromText("184,410.83", true));
        assertEquals("59A1-684.21", AnprSimulatorService.extractPlateFromText("59Al\n684.2l", true));
    }
}
