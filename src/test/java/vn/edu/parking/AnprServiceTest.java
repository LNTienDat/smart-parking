package vn.edu.parking;

import org.junit.jupiter.api.Test;
import vn.edu.parking.model.VehicleType;
import vn.edu.parking.service.AnprSimulatorService;
import vn.edu.parking.util.FormatUtil;

import java.awt.image.BufferedImage;

import static org.junit.jupiter.api.Assertions.*;

class AnprServiceTest {
    private final AnprSimulatorService anpr = new AnprSimulatorService();

    @Test
    void simulateGateCaptureProducesValidMotorbikePlateAndFrame() {
        AnprSimulatorService.CameraCapture cap = anpr.simulateGateCapture(VehicleType.MOTORBIKE);
        assertEquals(VehicleType.MOTORBIKE, cap.suggestedType());
        assertTrue(FormatUtil.isValidPlate(FormatUtil.normalizePlate(cap.detectedPlate())));
        assertNotNull(cap.frameImage());
        assertEquals(420, cap.frameImage().getWidth());
        assertEquals(190, cap.frameImage().getHeight());
    }

    @Test
    void simulateGateCaptureProducesValidCarPlateAndFrame() {
        AnprSimulatorService.CameraCapture cap = anpr.simulateGateCapture(VehicleType.CAR);
        assertEquals(VehicleType.CAR, cap.suggestedType());
        assertTrue(FormatUtil.isValidPlate(FormatUtil.normalizePlate(cap.detectedPlate())));
        assertNotNull(cap.frameImage());
    }

    @Test
    void renderSimulatedCameraFrameRendersExpectedDimensions() {
        BufferedImage frame = anpr.renderSimulatedCameraFrame("51H-886.99", VehicleType.CAR, "CAM-GATE-01 [STANDBY]");
        assertEquals(420, frame.getWidth());
        assertEquals(190, frame.getHeight());
    }
}
