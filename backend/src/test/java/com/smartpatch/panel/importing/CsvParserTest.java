package com.smartpatch.panel.importing;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

class CsvParserTest {

    @Test
    void parsesQuotedCommasAndEscapedQuotes() {
        List<List<String>> rows = CsvParser.parse("code,name,department\r\nIP-001,\"Alice, A\",\"Ops \"\"North\"\"\"\r\n");

        assertEquals(List.of("code", "name", "department"), rows.get(0));
        assertEquals(List.of("IP-001", "Alice, A", "Ops \"North\""), rows.get(1));
    }

    @Test
    void preservesEmptyTrailingFields() {
        List<List<String>> rows = CsvParser.parse("code,name,remark\nIP-002,,\n");

        assertEquals(List.of("IP-002", "", ""), rows.get(1));
    }
}
