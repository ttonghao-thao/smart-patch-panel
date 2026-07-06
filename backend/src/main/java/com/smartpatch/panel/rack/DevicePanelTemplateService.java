package com.smartpatch.panel.rack;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.stereotype.Service;

@Service
public class DevicePanelTemplateService {

    public List<GeneratedPort> generate(String layout, int requestedCount) {
        String normalized = normalize(layout);
        return switch (normalized) {
            case "SWITCH_24_4" -> switch24WithFourSfp();
            case "ELECTRONIC_PATCH_24" -> electronicPatch24();
            case "DTU_RACK_1U" -> dtuRack1u();
            default -> generic(Math.max(1, requestedCount));
        };
    }

    public String resolveLayout(String explicitLayout, String category, String name) {
        String explicit = normalize(explicitLayout);
        if (!"GENERIC".equals(explicit)) {
            return explicit;
        }
        String haystack = ((category == null ? "" : category) + " " + (name == null ? "" : name)).toUpperCase(Locale.ROOT);
        if (haystack.contains("DTU")) {
            return "DTU_RACK_1U";
        }
        if (haystack.contains("PATCH") || haystack.contains("配线") || haystack.contains("PP2424")) {
            return "ELECTRONIC_PATCH_24";
        }
        if (haystack.contains("SWITCH") || haystack.contains("交换") || haystack.contains("S5120")) {
            return "SWITCH_24_4";
        }
        return "GENERIC";
    }

    private List<GeneratedPort> switch24WithFourSfp() {
        List<GeneratedPort> ports = new ArrayList<>();
        for (int index = 1; index <= 24; index++) {
            int row = index <= 12 ? 1 : 2;
            int column = index <= 12 ? index : index - 12;
            ports.add(new GeneratedPort(
                "GE" + index,
                "RJ45",
                index,
                row,
                column,
                decimal(21.7 + (column - 1) * 5.03),
                row == 1 ? 47.6 : 62.4,
                3.8,
                10.4,
                decimal(21.7 + (column - 1) * 5.03),
                row == 1 ? 41.7 : 56.5,
                1.3
            ));
        }
        double[] sfpX = {77.0, 82.6, 77.0, 82.6};
        double[] sfpY = {47.6, 47.6, 63.0, 63.0};
        for (int index = 25; index <= 28; index++) {
            int offset = index - 25;
            ports.add(new GeneratedPort(
                "SFP" + index,
                "SFP+",
                index,
                offset < 2 ? 1 : 2,
                offset % 2 + 13,
                sfpX[offset],
                sfpY[offset],
                4.2,
                13.0,
                sfpX[offset],
                sfpY[offset] - 7.0,
                1.3
            ));
        }
        return ports;
    }

    private List<GeneratedPort> electronicPatch24() {
        List<GeneratedPort> ports = new ArrayList<>();
        for (int index = 1; index <= 24; index++) {
            double x = decimal(15.2 + (index - 1) * 3.74);
            ports.add(new GeneratedPort(
                "P" + index,
                "RJ45",
                index,
                1,
                index,
                x,
                55.3,
                2.95,
                11.2,
                x,
                43.6,
                1.35
            ));
        }
        return ports;
    }

    private List<GeneratedPort> dtuRack1u() {
        return List.of(
            new GeneratedPort("ETH0", "RJ45", 1, 1, 1, 26.7, 61.0, 4.4, 16.0, 26.1, 52.5, 1.2),
            new GeneratedPort("ETH1", "RJ45", 2, 1, 2, 31.0, 61.0, 4.4, 16.0, 31.7, 52.5, 1.2),
            new GeneratedPort("CONSOLE", "RJ45", 3, 1, 3, 37.1, 61.0, 4.4, 16.0, 38.0, 52.5, 1.2),
            new GeneratedPort("USB", "USB", 4, 1, 4, 43.0, 60.4, 2.5, 16.5, null, null, null)
        );
    }

    private List<GeneratedPort> generic(int count) {
        List<GeneratedPort> ports = new ArrayList<>();
        int columns = Math.min(count, 24);
        for (int index = 1; index <= count; index++) {
            int row = index > columns ? 2 : 1;
            int column = ((index - 1) % columns) + 1;
            ports.add(new GeneratedPort(
                "P" + index,
                "RJ45",
                index,
                row,
                column,
                decimal(column * 100.0 / (columns + 1)),
                count > columns && row == 2 ? 68.0 : 50.0,
                2.4,
                18.0,
                null,
                null,
                null
            ));
        }
        return ports;
    }

    private String normalize(String layout) {
        if (layout == null || layout.isBlank() || "AUTO".equalsIgnoreCase(layout)) {
            return "GENERIC";
        }
        return layout.trim().toUpperCase(Locale.ROOT);
    }

    private double decimal(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }

    public record GeneratedPort(
        String portName,
        String portType,
        int portOrder,
        int rowNo,
        int colNo,
        double xPercent,
        double yPercent,
        double widthPercent,
        double heightPercent,
        Double indicatorXPercent,
        Double indicatorYPercent,
        Double indicatorSizePercent
    ) {
    }
}
