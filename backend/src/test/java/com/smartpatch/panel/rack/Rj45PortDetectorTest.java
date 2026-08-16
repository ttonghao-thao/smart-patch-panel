package com.smartpatch.panel.rack;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import javax.imageio.ImageIO;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class Rj45PortDetectorTest {

    @Test
    void detectsBusinessPortsAndAuxPortsFromStandardPanelImage() {
        BufferedImage image = new BufferedImage(2172, 724, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        graphics.setColor(Color.WHITE);
        graphics.fillRect(0, 0, 2172, 724);
        graphics.setColor(Color.BLACK);
        graphics.fillRect(300, 300, 52, 46);
        graphics.fillRect(380, 300, 52, 46);
        graphics.fillRect(1940, 300, 52, 46);
        graphics.dispose();

        var ports = new Rj45PortDetector().detect(image);

        assertEquals(3, ports.size());
        assertEquals("1", ports.get(0).port());
        assertEquals("business", ports.get(0).role());
        assertEquals("2", ports.get(1).port());
        assertEquals("AUX1", ports.get(2).port());
        assertEquals("aux", ports.get(2).role());
        assertEquals(1, ports.get(0).row());
    }

    @Test
    void keepsCompleteCandidatesAtBothHorizontalImageEdges() {
        BufferedImage image = new BufferedImage(2172, 724, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        graphics.setColor(Color.WHITE);
        graphics.fillRect(0, 0, 2172, 724);
        graphics.setColor(Color.BLACK);
        graphics.fillRect(48, 300, 58, 50);
        graphics.fillRect(2040, 300, 94, 50);
        graphics.dispose();

        var ports = new Rj45PortDetector().detect(image);

        assertEquals(2, ports.size());
        assertEquals("1", ports.get(0).port());
        assertEquals(48, ports.get(0).x());
        assertEquals(58, ports.get(0).width());
        assertEquals("AUX1", ports.get(1).port());
        assertEquals(2040, ports.get(1).x());
        assertEquals(94, ports.get(1).width());
    }

    @Test
    void mapsDetectionsBackToOriginalImageCoordinatesWithoutStretching() {
        BufferedImage image = new BufferedImage(1086, 362, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        graphics.setColor(Color.WHITE);
        graphics.fillRect(0, 0, 1086, 362);
        graphics.setColor(Color.BLACK);
        graphics.fillRect(150, 150, 26, 23);
        graphics.dispose();

        var ports = new Rj45PortDetector().detect(image);

        assertEquals(1, ports.size());
        assertEquals(150, ports.get(0).x(), 1);
        assertEquals(150, ports.get(0).y(), 1);
        assertEquals(26, ports.get(0).width(), 1);
        assertEquals(23, ports.get(0).height(), 1);
    }

    @Test
    void numbersDualRowsTopThenBottomFromLeftToRight() {
        BufferedImage image = new BufferedImage(2172, 724, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        graphics.setColor(Color.WHITE);
        graphics.fillRect(0, 0, 2172, 724);
        graphics.setColor(Color.BLACK);
        graphics.fillRect(500, 240, 50, 44);
        graphics.fillRect(620, 240, 50, 44);
        graphics.fillRect(500, 360, 50, 44);
        graphics.fillRect(620, 360, 50, 44);
        graphics.dispose();

        var ports = new Rj45PortDetector().detect(image);

        assertEquals(4, ports.size());
        assertEquals("1", ports.get(0).port());
        assertEquals("2", ports.get(1).port());
        assertEquals("3", ports.get(2).port());
        assertEquals("4", ports.get(3).port());
        assertEquals(1, ports.get(0).row());
        assertEquals(2, ports.get(2).row());
    }

    @Test
    void detectsPortsOnDarkSwitchPanelWithLightPortFrames() {
        BufferedImage image = new BufferedImage(2172, 724, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        graphics.setColor(Color.WHITE);
        graphics.fillRect(0, 0, 2172, 724);
        graphics.setColor(new Color(44, 48, 54));
        graphics.fillRoundRect(120, 250, 1930, 220, 16, 16);

        for (int row = 0; row < 2; row++) {
            int y = 292 + row * 84;
            for (int col = 0; col < 24; col++) {
                int x = 340 + col * 62;
                graphics.setColor(new Color(230, 236, 240));
                graphics.fillRect(x, y, 48, 44);
                graphics.setColor(Color.BLACK);
                graphics.fillRect(x + 7, y + 7, 34, 30);
            }
        }
        graphics.dispose();

        var ports = new Rj45PortDetector().detect(image);

        assertEquals(48, ports.size());
        assertEquals("1", ports.get(0).port());
        assertEquals("24", ports.get(23).port());
        assertEquals("25", ports.get(24).port());
        assertEquals("48", ports.get(47).port());
    }

    @Test
    void detectsPortsFromExistingOverlayMarksWhenTemplateIsReRecognized() {
        BufferedImage image = new BufferedImage(2172, 724, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        graphics.setColor(Color.WHITE);
        graphics.fillRect(0, 0, 2172, 724);
        graphics.setColor(new Color(38, 42, 48));
        graphics.fillRoundRect(120, 250, 1930, 220, 16, 16);

        for (int row = 0; row < 2; row++) {
            int y = 292 + row * 84;
            for (int col = 0; col < 24; col++) {
                int x = 340 + col * 62;
                graphics.setColor(new Color(22, 190, 92));
                graphics.fillRect(x, y, 48, 44);
                graphics.setColor(new Color(64, 245, 128));
                graphics.drawRect(x, y, 48, 44);
            }
        }
        graphics.dispose();

        var ports = new Rj45PortDetector().detect(image);

        assertEquals(48, ports.size());
    }

    @Test
    void splitsConnectedOverlayMarkRowsIntoIndividualPorts() {
        BufferedImage image = new BufferedImage(2172, 724, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        graphics.setColor(Color.WHITE);
        graphics.fillRect(0, 0, 2172, 724);
        graphics.setColor(new Color(38, 42, 48));
        graphics.fillRoundRect(120, 250, 1930, 220, 16, 16);

        for (int row = 0; row < 2; row++) {
            int y = 292 + row * 84;
            for (int group = 0; group < 4; group++) {
                int x = 340 + group * 372;
                graphics.setColor(new Color(22, 190, 92));
                graphics.fillRect(x, y, 336, 44);
                graphics.setColor(new Color(64, 245, 128));
                for (int col = 0; col < 6; col++) {
                    graphics.drawRect(x + col * 56, y, 56, 44);
                }
            }
        }
        graphics.dispose();

        var ports = new Rj45PortDetector().detect(image);

        assertEquals(48, ports.size());
    }

    @Test
    void detectsPortsFromBundledDevicePanelImages() throws Exception {
        Rj45PortDetector detector = new Rj45PortDetector();

        var dtuPorts = detector.detect(ImageIO.read(Path.of("../frontend/public/device-panels/DTU-1U.png").toFile()));
        var switchOneUnitPorts = detector.detect(ImageIO.read(Path.of("../frontend/public/device-panels/SWITCH-1U-24.png").toFile()));
        var switchTwoUnitPorts = detector.detect(ImageIO.read(Path.of("../frontend/public/device-panels/SWITCH-2U-48.png").toFile()));
        var patchPorts = detector.detect(ImageIO.read(Path.of("../frontend/public/device-panels/PANEL-1U-24.png").toFile()));

        assertEquals(18, dtuPorts.size(), "DTU should detect 16 numbered ports and two auxiliary ports");
        assertEquals("1", dtuPorts.get(0).port());
        assertEquals("16", dtuPorts.get(15).port());
        assertEquals("AUX1", dtuPorts.get(16).port());
        assertEquals("AUX2", dtuPorts.get(17).port());

        assertEquals(26, switchOneUnitPorts.size(), () -> "1U switch detections: " + switchOneUnitPorts);
        assertEquals("1", switchOneUnitPorts.get(0).port());
        assertEquals("24", switchOneUnitPorts.get(23).port());
        assertEquals("AUX1", switchOneUnitPorts.get(24).port());
        assertEquals("AUX2", switchOneUnitPorts.get(25).port());
        assertTrue(switchOneUnitPorts.get(24).width() >= 28, "Console hot zone should not be clipped");
        assertTrue(switchOneUnitPorts.get(25).width() >= 28, "SFP hot zone should not be clipped");

        assertEquals(50, switchTwoUnitPorts.size(), "2U switch should detect 48 numbered ports and two auxiliary ports");
        assertEquals("1", switchTwoUnitPorts.get(0).port());
        assertEquals("24", switchTwoUnitPorts.get(23).port());
        assertEquals("AUX1", switchTwoUnitPorts.get(24).port());
        assertEquals("25", switchTwoUnitPorts.get(25).port());
        assertEquals("48", switchTwoUnitPorts.get(48).port());
        assertEquals("AUX2", switchTwoUnitPorts.get(49).port());
        assertTrue(switchTwoUnitPorts.get(24).width() >= 28, "Console hot zone should not be clipped");
        assertTrue(switchTwoUnitPorts.get(49).width() >= 28, "SFP/SFP+ hot zone should not be clipped");

        assertEquals(25, patchPorts.size(), () -> "patch panel detections: " + patchPorts);
        assertEquals("1", patchPorts.get(0).port());
        assertEquals("24", patchPorts.get(23).port());
        assertEquals("AUX1", patchPorts.get(24).port());
    }

    @Test
    void bundledDevicePanelImagesAreReadableByNginxWorker() throws Exception {
        for (String name : List.of("DTU-1U.png", "SWITCH-1U-24.png", "SWITCH-2U-48.png", "PANEL-1U-24.png")) {
            Path image = Path.of("../frontend/public/device-panels", name);
            assertTrue(Files.isReadable(image), name + " must be readable");
            if (!image.getFileSystem().supportedFileAttributeViews().contains("posix")) {
                continue;
            }
            Set<PosixFilePermission> permissions = Files.getPosixFilePermissions(image);
            assertTrue(permissions.contains(PosixFilePermission.OWNER_READ), name + " must be owner-readable");
            assertTrue(permissions.contains(PosixFilePermission.GROUP_READ), name + " must be group-readable");
            assertTrue(permissions.contains(PosixFilePermission.OTHERS_READ), name + " must be world-readable for nginx static serving");
        }
    }
}
