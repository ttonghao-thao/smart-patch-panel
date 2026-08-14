package com.smartpatch.panel.service.vct;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class VctResultParserTest {

    private final VctResultParser parser = new VctResultParser();

    @Test
    void parsesHuaweiAndH3cPairOutput() {
        VctParsedResult result = parser.parse("""
            Cable status:
              Pair A length: 12 meters
              Pair B length: 12 meters
              Pair C length: 8 meters
              Pair D length: 12 meters
              Pair A state: Ok
              Pair B state: Ok
              Pair C state: Abnormal(open)
              Pair D state: Ok
            """);

        assertThat(result.resultStatus()).isEqualTo("FAULT");
        assertThat(result.pairs().get("pairC").state()).isEqualTo("OPEN");
        assertThat(result.faultDistanceMeters()).isEqualByComparingTo("8");
    }

    @Test
    void parsesCiscoTdrTable() {
        VctParsedResult result = parser.parse("""
            Interface Speed Local pair Pair length Remote pair Pair status
            Gi1/0/1 1000M Pair A 15 +/- 1 meters Pair A Normal
                            Pair B 15 +/- 1 meters Pair B Normal
                            Pair C 15 +/- 1 meters Pair C Normal
                            Pair D 15 +/- 1 meters Pair D Normal
            """);

        assertThat(result.resultStatus()).isEqualTo("NORMAL");
        assertThat(result.pairs()).hasSize(4);
        assertThat(result.cableLengthMeters()).isEqualByComparingTo("15.00");
    }

    @Test
    void keepsUnsupportedAndUnknownDistinctFromSuccessfulDetection() {
        assertThat(parser.parse("Fiber ports are not supported").resultStatus()).isEqualTo("UNSUPPORTED");
        assertThat(parser.parse("command completed without structured result").resultStatus()).isEqualTo("UNKNOWN");
        VctParsedResult direct = parser.parse("Cable is open at 64 meters");
        assertThat(direct.resultStatus()).isEqualTo("FAULT");
        assertThat(direct.faultDistanceMeters()).isEqualByComparingTo("64");
    }
}
