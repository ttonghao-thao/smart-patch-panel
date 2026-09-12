package com.smartpatch.panel.resource;

import java.util.List;

public record CrudResource(
    String key,
    String apiGroup,
    String domain,
    String tableName,
    List<String> writableColumns,
    List<String> searchableColumns,
    List<String> sensitiveColumns,
    boolean mutable
) {
}
