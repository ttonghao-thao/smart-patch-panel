package com.smartpatch.panel.rack;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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

        var ports = new Rj45PortDetector().detect(image).ports();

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

        var ports = new Rj45PortDetector().detect(image).ports();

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

        var ports = new Rj45PortDetector().detect(image).ports();

        assertEquals(1, ports.size());
        assertEquals(150, ports.get(0).x(), 1);
        assertEquals(150, ports.get(0).y(), 1);
        assertEquals(26, ports.get(0).width(), 1);
        assertEquals(23, ports.get(0).height(), 1);
    }

    @Test
    void scansTheTopAndBottomOfAnOptimizedFourUnitImage() {
        BufferedImage image = new BufferedImage(3200, 1200, BufferedImage.TYPE_INT_RGB);
        var graphics = image.createGraphics();
        graphics.setColor(Color.WHITE);
        graphics.fillRect(0, 0, image.getWidth(), image.getHeight());
        graphics.setColor(Color.BLACK);
        graphics.fillRect(300, 80, 80, 70);
        graphics.fillRect(300, 1040, 80, 70);
        graphics.dispose();

        var ports = new Rj45PortDetector().detect(image).ports();

        assertEquals(2, ports.size());
        assertEquals(80, ports.get(0).y(), 2);
        assertEquals(1040, ports.get(1).y(), 2);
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

        var ports = new Rj45PortDetector().detect(image).ports();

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

        var ports = new Rj45PortDetector().detect(image).ports();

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

        var ports = new Rj45PortDetector().detect(image).ports();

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

        var ports = new Rj45PortDetector().detect(image).ports();

        assertEquals(48, ports.size());
    }

    @Test
    void alignsBundledPortBoxesWithPrintedLabelsAndActualSockets() throws Exception {
        var dtu = readBundledPanel("default-dtu-1u-front.png");
        assertEquals(18, dtu.size());
        assertEquals("16", dtu.get(15).port());
        assertPort(dtu, "AUX1", 1592, 163, 1, "RJ45");
        assertPort(dtu, "AUX2", 2116, 170, 1, "SFP");

        var switchOneUnit = readBundledPanel("default-sw-1u-24-front.png");
        assertEquals(30, switchOneUnit.size());
        assertPort(switchOneUnit, "1", 1555, 120, 1, "RJ45");
        assertPort(switchOneUnit, "2", 1555, 214, 2, "RJ45");
        assertPort(switchOneUnit, "MGMT", 246, 111, 1, "RJ45");
        assertPort(switchOneUnit, "27", 2987, 118, 1, "SFP");

        var switchTwoUnit = readBundledPanel("default-sw-2u-48-front.png");
        assertEquals(52, switchTwoUnit.size());
        assertPort(switchTwoUnit, "1", 358, 239, 1, "RJ45");
        assertPort(switchTwoUnit, "2", 358, 427, 2, "RJ45");
        assertPort(switchTwoUnit, "25", 1570, 239, 1, "RJ45");
        assertPort(switchTwoUnit, "48", 2638, 431, 2, "RJ45");
        assertPort(switchTwoUnit, "AUX1", 2811, 225, 1, "SFP");
        assertPort(switchTwoUnit, "AUX4", 2961, 449, 2, "RJ45");
        assertTrue(switchTwoUnit.stream().noneMatch(port -> port.x() < 290), "Mounting ears and status panel have no ports");

        var patch = readBundledPanel("default-panel-1u-24-front.png");
        assertEquals(25, patch.size());
        assertPort(patch, "1", 170, 153, 1, "RJ45");
        assertPort(patch, "24", 2825, 154, 1, "RJ45");
        assertPort(patch, "AUX1", 3030, 215, 2, "RJ45");
    }

    @Test
    void onlyUsesReferenceCoordinatesForMatchingImagePixels() throws Exception {
        BufferedImage image = ImageIO.read(Path.of("../frontend/public/device-panels/default-sw-2u-48-front.png").toFile());
        image.setRGB(1, 1, 0xFFFFFFFF);
        var result = new Rj45PortDetector().detect(image);

        assertFalse(result.calibrated());
        assertTrue(result.ports().size() >= 48);
        assertTrue(result.ports().stream().noneMatch(port -> port.height() > 180),
            "A tall logo or status area must not invalidate the genuine candidates");
    }

    private List<Rj45PortDetector.DetectedPort> readBundledPanel(String file) throws Exception {
        BufferedImage image = ImageIO.read(Path.of("../frontend/public/device-panels", file).toFile());
        var result = new Rj45PortDetector().detect(image);
        assertTrue(result.calibrated(), file + " reference must match the actual bundled image");
        assertEquals(result.ports().size(), result.ports().stream().map(Rj45PortDetector.DetectedPort::port).distinct().count());
        for (var port : result.ports()) {
            assertTrue(port.x() > 0 && port.y() > 0);
            assertTrue(port.x() + port.width() <= image.getWidth() && port.y() + port.height() <= image.getHeight());
        }
        return result.ports();
    }

    private void assertPort(List<Rj45PortDetector.DetectedPort> ports, String label, int centerX, int centerY, int row, String type) {
        var port = ports.stream().filter(candidate -> candidate.port().equals(label)).findFirst().orElseThrow();
        assertEquals(centerX, port.centerX(), 2, label + " X");
        assertEquals(centerY, port.centerY(), 2, label + " Y");
        assertEquals(row, port.row(), label + " row");
        assertEquals(type, port.type(), label + " type");
    }

    @Test
    void bundledPanelsAreReadableByNginxAndUseTheStandardCanvas() throws Exception {
        for (String name : List.of("default-cable-1u-front.png", "default-cable-1u-rear.png",
                "default-dtu-1u-front.png", "default-dtu-1u-rear.png",
                "default-panel-1u-24-front.png", "default-panel-1u-24-rear.png",
                "default-sw-1u-24-front.png", "default-sw-1u-24-rear.png",
                "default-sw-2u-48-front.png", "default-sw-2u-48-rear.png")) {
            Path image = Path.of("../frontend/public/device-panels", name);
            assertTrue(Files.isReadable(image), name + " must be readable");
            int uHeight = name.startsWith("default-sw-2u-") ? 2 : 1;
            BufferedImage panel = ImageIO.read(image.toFile());
            assertEquals(DevicePanelImage.WIDTH, panel.getWidth(), name);
            assertEquals(uHeight * DevicePanelImage.HEIGHT_PER_U, panel.getHeight(), name);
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
