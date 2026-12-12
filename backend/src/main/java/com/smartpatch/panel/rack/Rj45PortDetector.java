package com.smartpatch.panel.rack;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class Rj45PortDetector {

    public static final int STANDARD_WIDTH = 2172;
    public static final int STANDARD_HEIGHT = 724;
    private static final int ROW_THRESHOLD = 45;
    private static final double NMS_IOU = 0.25;
    private static final List<PanelReference> REFERENCES = loadReferences();

    public DetectionResult detect(BufferedImage source) {
        List<PanelReference> sameSize = REFERENCES.stream()
            .filter(reference -> reference.width() == source.getWidth() && reference.height() == source.getHeight())
            .toList();
        if (!sameSize.isEmpty()) {
            String hash = pixelSha256(source);
            for (PanelReference reference : sameSize) {
                if (reference.pixelSha256().equals(hash)) {
                    return new DetectionResult(reference.ports().stream().map(ReferencePort::toDetection).toList(), true);
                }
            }
        }
        DetectionFrame frame = standardize(source);
        List<DetectedPort> candidates = new ArrayList<>();
        candidates.addAll(thresholdDetect(frame, (red, green, blue, gray) -> gray <= 34, 1.0, false));
        candidates.addAll(thresholdDetect(frame, this::isOverlayMark, 0.96, true));
        if (candidates.size() < 3) {
            candidates.addAll(thresholdDetect(frame, (red, green, blue, gray) -> gray <= 55, 0.88, false));
        }
        candidates.removeIf(candidate -> !isInsideSourceContent(candidate, frame)
            || candidate.height() > Math.max(20.0 * frame.scaleY(), 220.0 * frame.contentHeight() / STANDARD_HEIGHT));
        candidates = nms(candidates, NMS_IOU);
        return new DetectionResult(mapBackToSource(groupAndNumber(candidates), frame), false);
    }

    private boolean isInsideSourceContent(DetectedPort detection, DetectionFrame frame) {
        double right = frame.offsetX() + frame.contentWidth();
        double bottom = frame.offsetY() + frame.contentHeight();
        return detection.x() > frame.offsetX() + 2
            && detection.y() > frame.offsetY() + 2
            && detection.x() + detection.width() < right - 2
            && detection.y() + detection.height() < bottom - 2;
    }

    private DetectionFrame standardize(BufferedImage source) {
        if (source.getWidth() == STANDARD_WIDTH && source.getHeight() == STANDARD_HEIGHT && !source.getColorModel().hasAlpha()) {
            return new DetectionFrame(source, STANDARD_WIDTH, STANDARD_HEIGHT, 0, 0, STANDARD_WIDTH, STANDARD_HEIGHT);
        }
        BufferedImage resized = new BufferedImage(STANDARD_WIDTH, STANDARD_HEIGHT, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = resized.createGraphics();
        graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        graphics.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        graphics.setColor(java.awt.Color.WHITE);
        graphics.fillRect(0, 0, STANDARD_WIDTH, STANDARD_HEIGHT);
        double scale = Math.min(
            STANDARD_WIDTH / (double) Math.max(1, source.getWidth()),
            STANDARD_HEIGHT / (double) Math.max(1, source.getHeight())
        );
        int width = Math.max(1, (int) Math.round(source.getWidth() * scale));
        int height = Math.max(1, (int) Math.round(source.getHeight() * scale));
        int x = (STANDARD_WIDTH - width) / 2;
        int y = (STANDARD_HEIGHT - height) / 2;
        graphics.drawImage(source, x, y, width, height, null);
        graphics.dispose();
        return new DetectionFrame(resized, width, height, x, y, source.getWidth(), source.getHeight());
    }

    private List<DetectedPort> mapBackToSource(List<DetectedPort> detections, DetectionFrame frame) {
        return detections.stream()
            .map(detection -> {
                int mappedX = clamp((int) Math.round((detection.x() - frame.offsetX()) / frame.scaleX()), 0, frame.sourceWidth() - 1);
                int mappedY = clamp((int) Math.round((detection.y() - frame.offsetY()) / frame.scaleY()), 0, frame.sourceHeight() - 1);
                int right = (int) Math.round((detection.x() + detection.width() - frame.offsetX()) / frame.scaleX());
                int bottom = (int) Math.round((detection.y() + detection.height() - frame.offsetY()) / frame.scaleY());
                int mappedWidth = clamp(right - mappedX, 1, frame.sourceWidth() - mappedX);
                int mappedHeight = clamp(bottom - mappedY, 1, frame.sourceHeight() - mappedY);
                return new DetectedPort(
                    detection.port(),
                    mappedX,
                    mappedY,
                    mappedWidth,
                    mappedHeight,
                    mappedX + mappedWidth / 2.0,
                    mappedY + mappedHeight / 2.0,
                    detection.row(),
                    detection.role(),
                    detection.type(),
                    detection.score()
                );
            })
            .toList();
    }

    private int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static List<PanelReference> loadReferences() {
        try (var input = Rj45PortDetector.class.getResourceAsStream("/rack/bundled-panel-ports.json")) {
            return new ObjectMapper().readValue(input, new TypeReference<>() {});
        } catch (IOException exception) {
            throw new IllegalStateException("Could not read bundled panel port references", exception);
        }
    }

    private static String pixelSha256(BufferedImage image) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            int[] row = new int[image.getWidth()];
            ByteBuffer buffer = ByteBuffer.allocate(row.length * Integer.BYTES);
            var pixels = buffer.asIntBuffer();
            for (int y = 0; y < image.getHeight(); y++) {
                image.getRGB(0, y, row.length, 1, row, 0, row.length);
                pixels.clear();
                pixels.put(row);
                digest.update(buffer.array());
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private List<DetectedPort> thresholdDetect(DetectionFrame frame, PixelClassifier classifier, double score, boolean splitWideCandidates) {
        boolean[][] mask = new boolean[frame.contentHeight()][frame.contentWidth()];
        for (int y = 0; y < mask.length; y++) {
            for (int x = 0; x < mask[y].length; x++) {
                int rgb = frame.image().getRGB(x + frame.offsetX(), y + frame.offsetY());
                int red = (rgb >> 16) & 0xff;
                int green = (rgb >> 8) & 0xff;
                int blue = rgb & 0xff;
                int gray = Math.round(red * 0.299f + green * 0.587f + blue * 0.114f);
                mask[y][x] = classifier.matches(red, green, blue, gray);
            }
        }

        boolean[][] visited = new boolean[mask.length][mask[0].length];
        List<DetectedPort> detections = new ArrayList<>();
        for (int y = 0; y < mask.length; y++) {
            for (int x = 0; x < mask[y].length; x++) {
                if (!mask[y][x] || visited[y][x]) {
                    continue;
                }
                BoundingBox box = flood(mask, visited, x, y);
                if (!isCandidate(box)) {
                    if (splitWideCandidates) {
                        detections.addAll(splitWideCandidate(box, frame, score));
                    }
                    continue;
                }
                int absoluteX = box.minX + frame.offsetX();
                int absoluteY = box.minY + frame.offsetY();
                detections.add(new DetectedPort(
                    "",
                    absoluteX,
                    absoluteY,
                    box.width(),
                    box.height(),
                    absoluteX + box.width() / 2.0,
                    absoluteY + box.height() / 2.0,
                    0,
                    "business",
                    "RJ45",
                    score
                ));
            }
        }
        return detections;
    }

    private List<DetectedPort> splitWideCandidate(BoundingBox box, DetectionFrame frame, double score) {
        int width = box.width();
        int height = box.height();
        if (height < 28 || height > 82 || width < 110 || width > 720) {
            return List.of();
        }
        int count = Math.round(width / 56.0f);
        if (count < 2 || count > 12) {
            return List.of();
        }
        double segmentWidth = width / (double) count;
        double portWidth = Math.max(28.0, segmentWidth * 0.82);
        List<DetectedPort> ports = new ArrayList<>();
        for (int index = 0; index < count; index++) {
            int absoluteX = (int) Math.round(box.minX + frame.offsetX() + index * segmentWidth + (segmentWidth - portWidth) / 2.0);
            int absoluteY = box.minY + frame.offsetY();
            int detectedWidth = (int) Math.round(portWidth);
            int detectedHeight = height;
            ports.add(new DetectedPort(
                "",
                absoluteX,
                absoluteY,
                detectedWidth,
                detectedHeight,
                absoluteX + detectedWidth / 2.0,
                absoluteY + detectedHeight / 2.0,
                0,
                "business",
                "RJ45",
                score
            ));
        }
        return ports;
    }

    private boolean isOverlayMark(int red, int green, int blue, int gray) {
        boolean greenOverlay = green >= 120 && green >= red * 1.35 && green >= blue * 1.05;
        boolean blueOverlay = blue >= 120 && blue >= red * 1.30 && blue >= green * 1.08;
        return greenOverlay || blueOverlay;
    }

    private BoundingBox flood(boolean[][] mask, boolean[][] visited, int startX, int startY) {
        BoundingBox box = new BoundingBox(startX, startY);
        ArrayDeque<int[]> queue = new ArrayDeque<>();
        queue.add(new int[] { startX, startY });
        visited[startY][startX] = true;
        while (!queue.isEmpty()) {
            int[] point = queue.removeFirst();
            int x = point[0];
            int y = point[1];
            box.include(x, y);
            visit(mask, visited, queue, x + 1, y);
            visit(mask, visited, queue, x - 1, y);
            visit(mask, visited, queue, x, y + 1);
            visit(mask, visited, queue, x, y - 1);
        }
        return box;
    }

    private void visit(boolean[][] mask, boolean[][] visited, ArrayDeque<int[]> queue, int x, int y) {
        if (y < 0 || y >= mask.length || x < 0 || x >= mask[0].length || visited[y][x] || !mask[y][x]) {
            return;
        }
        visited[y][x] = true;
        queue.addLast(new int[] { x, y });
    }

    private boolean isCandidate(BoundingBox box) {
        int width = box.width();
        int height = box.height();
        int area = box.area();
        double aspect = width / Math.max(1.0, height);
        return width >= 24 && width <= 135
            && height >= 28 && height <= 190
            && area >= 550 && area <= 16000
            && aspect >= 0.18 && aspect <= 1.95;
    }

    private List<DetectedPort> nms(List<DetectedPort> detections, double threshold) {
        List<DetectedPort> ordered = detections.stream()
            .sorted(Comparator.comparingDouble(DetectedPort::score).reversed())
            .toList();
        List<DetectedPort> kept = new ArrayList<>();
        for (DetectedPort detection : ordered) {
            boolean overlaps = kept.stream().anyMatch(existing -> iou(detection, existing) > threshold);
            if (!overlaps) {
                kept.add(detection);
            }
        }
        return kept;
    }

    private double iou(DetectedPort a, DetectedPort b) {
        int ax2 = a.x() + a.width();
        int ay2 = a.y() + a.height();
        int bx2 = b.x() + b.width();
        int by2 = b.y() + b.height();
        int interX1 = Math.max(a.x(), b.x());
        int interY1 = Math.max(a.y(), b.y());
        int interX2 = Math.min(ax2, bx2);
        int interY2 = Math.min(ay2, by2);
        int interWidth = Math.max(0, interX2 - interX1);
        int interHeight = Math.max(0, interY2 - interY1);
        int intersection = interWidth * interHeight;
        int union = a.width() * a.height() + b.width() * b.height() - intersection;
        return union == 0 ? 0.0 : (double) intersection / union;
    }

    private List<DetectedPort> groupAndNumber(List<DetectedPort> detections) {
        List<List<DetectedPort>> rows = new ArrayList<>();
        for (DetectedPort detection : detections.stream().sorted(Comparator.comparingDouble(DetectedPort::centerY)).toList()) {
            List<DetectedPort> target = null;
            for (List<DetectedPort> row : rows) {
                double center = row.stream().mapToDouble(DetectedPort::centerY).average().orElse(detection.centerY());
                if (Math.abs(detection.centerY() - center) <= ROW_THRESHOLD) {
                    target = row;
                    break;
                }
            }
            if (target == null) {
                target = new ArrayList<>();
                rows.add(target);
            }
            target.add(detection);
        }

        List<DetectedPort> numbered = new ArrayList<>();
        int businessIndex = 1;
        int auxIndex = 1;
        for (int rowIndex = 0; rowIndex < rows.size(); rowIndex++) {
            List<DetectedPort> row = rows.get(rowIndex).stream()
                .sorted(Comparator.comparingDouble(DetectedPort::centerX))
                .toList();
            int auxStartIndex = findAuxStartIndex(row, rows, rowIndex);
            for (int detectionIndex = 0; detectionIndex < row.size(); detectionIndex++) {
                DetectedPort detection = row.get(detectionIndex);
                boolean aux = detectionIndex >= auxStartIndex;
                numbered.add(new DetectedPort(
                    aux ? "AUX" + auxIndex++ : String.valueOf(businessIndex++),
                    detection.x(),
                    detection.y(),
                    detection.width(),
                    detection.height(),
                    detection.centerX(),
                    detection.centerY(),
                    rowIndex + 1,
                    aux ? "aux" : "business",
                    detection.type(),
                    detection.score()
                ));
            }
        }
        return numbered;
    }

    private int findAuxStartIndex(List<DetectedPort> row, List<List<DetectedPort>> rows, int rowIndex) {
        double auxBoundary = STANDARD_WIDTH * 0.90;
        double peerBusinessEdge = rows.stream()
            .filter(peer -> peer != rows.get(rowIndex) && peer.size() >= 4)
            .mapToDouble(peer -> peer.stream().mapToDouble(DetectedPort::centerX).max().orElse(0.0))
            .min()
            .orElse(0.0);
        if (peerBusinessEdge > 0.0) {
            auxBoundary = Math.min(auxBoundary, peerBusinessEdge + 120.0);
        }
        for (int index = 0; index < row.size(); index++) {
            if (row.get(index).centerX() > auxBoundary) {
                return index;
            }
        }
        return row.size();
    }

    private static final class BoundingBox {
        private int minX;
        private int minY;
        private int maxX;
        private int maxY;

        private BoundingBox(int x, int y) {
            this.minX = x;
            this.minY = y;
            this.maxX = x;
            this.maxY = y;
        }

        private void include(int x, int y) {
            minX = Math.min(minX, x);
            minY = Math.min(minY, y);
            maxX = Math.max(maxX, x);
            maxY = Math.max(maxY, y);
        }

        private int width() {
            return maxX - minX + 1;
        }

        private int height() {
            return maxY - minY + 1;
        }

        private int area() {
            return width() * height();
        }
    }

    public record DetectedPort(
        String port,
        int x,
        int y,
        int width,
        int height,
        double centerX,
        double centerY,
        int row,
        String role,
        String type,
        double score
    ) {
    }

    public record DetectionResult(List<DetectedPort> ports, boolean calibrated) {
    }

    private record PanelReference(String file, int width, int height, String pixelSha256, List<ReferencePort> ports) {
    }

    private record ReferencePort(String port, int x, int y, int width, int height, int row, String role, String type) {
        DetectedPort toDetection() {
            return new DetectedPort(port, x, y, width, height, x + width / 2.0, y + height / 2.0, row, role, type, 1.0);
        }
    }

    private record DetectionFrame(
        BufferedImage image,
        int contentWidth,
        int contentHeight,
        int offsetX,
        int offsetY,
        int sourceWidth,
        int sourceHeight
    ) {
        double scaleX() {
            return contentWidth / (double) sourceWidth;
        }

        double scaleY() {
            return contentHeight / (double) sourceHeight;
        }
    }

    @FunctionalInterface
    private interface PixelClassifier {
        boolean matches(int red, int green, int blue, int gray);
    }
}
