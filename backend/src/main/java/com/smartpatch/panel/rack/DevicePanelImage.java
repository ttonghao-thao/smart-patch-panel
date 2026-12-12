package com.smartpatch.panel.rack;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Set;
import javax.imageio.ImageIO;
import org.springframework.http.HttpStatus;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

public final class DevicePanelImage {

    public static final int WIDTH = 3200;
    public static final int HEIGHT_PER_U = 300;
    public static final Set<Integer> STANDARD_U_HEIGHTS = Set.of(1, 2, 4);

    private DevicePanelImage() {
    }

    public static String defaultFrontUrl(String deviceType, int uHeight) {
        if (uHeight == 2 && "SWITCH".equals(deviceType)) {
            return "/device-panels/default-sw-2u-48-front.png";
        }
        if (uHeight != 1) {
            return null;
        }
        return switch (deviceType) {
            case "CABLE_MANAGER" -> "/device-panels/default-cable-1u-front.png";
            case "DTU" -> "/device-panels/default-dtu-1u-front.png";
            case "ELECTRONIC_PATCH_PANEL" -> "/device-panels/default-panel-1u-24-front.png";
            case "SWITCH" -> "/device-panels/default-sw-1u-24-front.png";
            default -> null;
        };
    }

    public static Prepared prepare(MultipartFile file, int uHeight, long maxBytes, String label) {
        if (file.getSize() > maxBytes) {
            throw badRequest(label + "超过文件大小限制");
        }
        String contentType = String.valueOf(file.getContentType()).toLowerCase(Locale.ROOT);
        String format = switch (contentType) {
            case "image/png" -> "png";
            case "image/jpeg", "image/jpg" -> "jpeg";
            default -> throw badRequest(label + "仅支持 PNG、JPG 或 JPEG 图片");
        };
        String name = String.valueOf(file.getOriginalFilename()).toLowerCase(Locale.ROOT);
        if (file.isEmpty() || (format.equals("png") ? !name.endsWith(".png") : !name.endsWith(".jpg") && !name.endsWith(".jpeg"))) {
            throw badRequest(label + "仅支持 PNG、JPG 或 JPEG 图片");
        }
        // Scale unusually tall custom models down uniformly to bound the maximum raster size.
        int fullHeight = HEIGHT_PER_U * uHeight;
        int height = Math.min(WIDTH, fullHeight);
        int width = (int) Math.round(WIDTH * (height / (double) fullHeight));
        try (var stream = file.getInputStream(); var input = ImageIO.createImageInputStream(stream)) {
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) {
                throw badRequest(label + "无法读取");
            }
            var reader = readers.next();
            try {
                if (!format.equalsIgnoreCase(reader.getFormatName())) {
                    throw badRequest(label + "内容与文件格式不一致");
                }
                reader.setInput(input);
                int originalWidth = reader.getWidth(0);
                int originalHeight = reader.getHeight(0);
                double scale = Math.min(width / (double) originalWidth, height / (double) originalHeight);
                int contentWidth = Math.max(1, (int) Math.round(originalWidth * scale));
                int contentHeight = Math.max(1, (int) Math.round(originalHeight * scale));
                var params = reader.getDefaultReadParam();
                int subsampling = Math.max(1, (int) Math.floor(1 / scale));
                params.setSourceSubsampling(subsampling, subsampling, 0, 0);
                BufferedImage source = reader.read(0, params);
                if (originalWidth == width && originalHeight == height) {
                    return new Prepared(source, originalWidth, originalHeight);
                }
                BufferedImage canvas = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
                Graphics2D graphics = canvas.createGraphics();
                try {
                    graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                    graphics.drawImage(source, (width - contentWidth) / 2, (height - contentHeight) / 2,
                        contentWidth, contentHeight, null);
                } finally {
                    graphics.dispose();
                }
                return new Prepared(canvas, originalWidth, originalHeight);
            } finally {
                reader.dispose();
            }
        } catch (IOException error) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, label + "无法读取", error);
        }
    }

    public static void write(BufferedImage image, Path target) throws IOException {
        Files.createDirectories(target.getParent());
        try {
            if (!ImageIO.write(image, "png", target.toFile())) {
                throw new IOException("PNG writer unavailable");
            }
        } catch (IOException exception) {
            try {
                Files.deleteIfExists(target);
            } catch (IOException cleanupFailure) {
                exception.addSuppressed(cleanupFailure);
            }
            throw exception;
        }
    }

    private static ResponseStatusException badRequest(String reason) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, reason);
    }

    public record Prepared(BufferedImage image, int originalWidth, int originalHeight) {
    }
}
