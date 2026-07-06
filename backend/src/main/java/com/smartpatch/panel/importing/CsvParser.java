package com.smartpatch.panel.importing;

import java.util.ArrayList;
import java.util.List;

public final class CsvParser {

    private CsvParser() {
    }

    public static List<List<String>> parse(String content) {
        List<List<String>> rows = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder value = new StringBuilder();
        boolean quoted = false;
        boolean rowHasContent = false;

        for (int i = 0; i < content.length(); i++) {
            char current = content.charAt(i);
            if (quoted) {
                if (current == '"') {
                    if (i + 1 < content.length() && content.charAt(i + 1) == '"') {
                        value.append('"');
                        i++;
                    } else {
                        quoted = false;
                    }
                } else {
                    value.append(current);
                }
                rowHasContent = true;
                continue;
            }

            if (current == '"') {
                quoted = true;
                rowHasContent = true;
            } else if (current == ',') {
                row.add(value.toString());
                value.setLength(0);
                rowHasContent = true;
            } else if (current == '\n' || current == '\r') {
                if (current == '\r' && i + 1 < content.length() && content.charAt(i + 1) == '\n') {
                    i++;
                }
                if (rowHasContent || !row.isEmpty() || !value.isEmpty()) {
                    row.add(value.toString());
                    rows.add(row);
                }
                row = new ArrayList<>();
                value.setLength(0);
                rowHasContent = false;
            } else {
                value.append(current);
                rowHasContent = true;
            }
        }

        if (rowHasContent || !row.isEmpty() || !value.isEmpty()) {
            row.add(value.toString());
            rows.add(row);
        }
        return rows;
    }
}
