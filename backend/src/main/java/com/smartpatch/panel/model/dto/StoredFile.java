package com.smartpatch.panel.model.dto;

public record StoredFile(String fileName, String url, String contentType, long size) {
}
