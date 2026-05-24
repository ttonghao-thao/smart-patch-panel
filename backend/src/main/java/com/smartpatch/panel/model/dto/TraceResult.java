package com.smartpatch.panel.model.dto;

import java.util.List;

public record TraceResult(List<TraceNode> nodes, List<TraceEdge> edges) {
}
