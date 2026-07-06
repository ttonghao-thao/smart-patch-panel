package com.smartpatch.panel.resource;

import java.util.List;

public record CrudResource(
    String key,
    String domain,
    String tableName,
    List<String> writableColumns,
    List<String> searchableColumns
) {
}
