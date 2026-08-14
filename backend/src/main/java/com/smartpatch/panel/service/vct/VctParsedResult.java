package com.smartpatch.panel.service.vct;

import java.math.BigDecimal;
import java.util.Map;

public record VctParsedResult(
    String resultStatus,
    Map<String, PairResult> pairs,
    BigDecimal cableLengthMeters,
    BigDecimal faultDistanceMeters,
    String message
) {

    public record PairResult(String state, BigDecimal lengthMeters) {
    }
}
