package com.smartpatch.panel.rack;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class Rj45PortDetector {

    public static final int STANDARD_WIDTH = 2172;
    public static final int STANDARD_HEIGHT = 724;
    private static final int ROI_X1 = 40;
    private static final int ROI_X2 = STANDARD_WIDTH;
    private static final int ROI_Y1 = 120;
    private static final int ROI_Y2 = 560;
    private static final int ROW_THRESHOLD = 45;
    private static final double NMS_IOU = 0.25;

    public List<DetectedPort> detect(BufferedImage source) {
        DetectionFrame frame = standardize(source);
        BufferedImage image = frame.image();
        List<DetectedPort> candidates = new ArrayList<>();
        candidates.addAll(thresholdDetect(image, (red, green, blue, gray) -> gray <= 34, 1.0, false));
        candidates.addAll(thresholdDetect(image, this::isOverlayMark, 0.96, true));
        if (candidates.size() < 3) {
            candidates.addAll(thresholdDetect(image, (red, green, blue, gray) -> gray <= 55, 0.88, false));
        }
        candidates.removeIf(candidate -> !isInsideSourceContent(candidate, frame));
        candidates = nms(candidates, NMS_IOU);
        return mapBackToSource(groupAndNumber(candidates), frame);
    }

    private boolean isInsideSourceContent(DetectedPort detection, DetectionFrame frame) {
        double right = frame.offsetX() + frame.sourceWidth() * frame.scale();
        double bottom = frame.offsetY() + frame.sourceHeight() * frame.scale();
        return detection.x() > frame.offsetX() + 2
            && detection.y() > frame.offsetY() + 2
            && detection.x() + detection.width() < right - 2
            && detection.y() + detection.height() < bottom - 2;
    }

    private DetectionFrame standardize(BufferedImage source) {
        if (source.getWidth() == STANDARD_WIDTH && source.getHeight() == STANDARD_HEIGHT) {
            return new DetectionFrame(source, 1.0, 0.0, 0.0, source.getWidth(), source.getHeight());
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
        return new DetectionFrame(resized, scale, x, y, source.getWidth(), source.getHeight());
    }

    private List<DetectedPort> mapBackToSource(List<DetectedPort> detections, DetectionFrame frame) {
        if (frame.scale() == 1.0 && frame.offsetX() == 0.0 && frame.offsetY() == 0.0) {
            return detections;
        }
        return detections.stream()
            .map(detection -> {
                double x = (detection.x() - frame.offsetX()) / frame.scale();
                double y = (detection.y() - frame.offsetY()) / frame.scale();
                double width = detection.width() / frame.scale();
                double height = detection.height() / frame.scale();
                int mappedX = clamp((int) Math.round(x), 0, frame.sourceWidth() - 1);
                int mappedY = clamp((int) Math.round(y), 0, frame.sourceHeight() - 1);
                int mappedWidth = Math.max(1, Math.min(frame.sourceWidth() - mappedX, (int) Math.round(width)));
                int mappedHeight = Math.max(1, Math.min(frame.sourceHeight() - mappedY, (int) Math.round(height)));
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

    private List<DetectedPort> thresholdDetect(BufferedImage image, PixelClassifier classifier, double score, boolean splitWideCandidates) {
        boolean[][] mask = new boolean[ROI_Y2 - ROI_Y1][ROI_X2 - ROI_X1];
        for (int y = ROI_Y1; y < ROI_Y2; y++) {
            for (int x = ROI_X1; x < ROI_X2; x++) {
                int rgb = image.getRGB(x, y);
                int red = (rgb >> 16) & 0xff;
                int green = (rgb >> 8) & 0xff;
                int blue = rgb & 0xff;
                int gray = Math.round(red * 0.299f + green * 0.587f + blue * 0.114f);
                mask[y - ROI_Y1][x - ROI_X1] = classifier.matches(red, green, blue, gray);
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
                        detections.addAll(splitWideCandidate(box, score));
                    }
                    continue;
                }
                int absoluteX = box.minX + ROI_X1;
                int absoluteY = box.minY + ROI_Y1;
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

    private List<DetectedPort> splitWideCandidate(BoundingBox box, double score) {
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
            int absoluteX = (int) Math.round(box.minX + ROI_X1 + index * segmentWidth + (segmentWidth - portWidth) / 2.0);
            int absoluteY = box.minY + ROI_Y1;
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

    private record DetectionFrame(
        BufferedImage image,
        double scale,
        double offsetX,
        double offsetY,
        int sourceWidth,
        int sourceHeight
    ) {
    }

    @FunctionalInterface
    private interface PixelClassifier {
        boolean matches(int red, int green, int blue, int gray);
    }
}
