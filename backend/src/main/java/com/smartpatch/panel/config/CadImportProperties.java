package com.smartpatch.panel.config;

import java.util.ArrayList;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.cad-import")
public class CadImportProperties {

    private String converterUrl = "embedded";
    private String embeddedScript = "../cad-converter/app.py";
    private long maxFileSizeBytes = 256L * 1024L * 1024L;
    private List<String> allowedExtensions = new ArrayList<>(List.of("dxf"));
    private boolean enableDwg;

    public String getConverterUrl() {
        return converterUrl;
    }

    public void setConverterUrl(String converterUrl) {
        this.converterUrl = converterUrl;
    }

    public String getEmbeddedScript() {
        return embeddedScript;
    }

    public void setEmbeddedScript(String embeddedScript) {
        this.embeddedScript = embeddedScript;
    }

    public long getMaxFileSizeBytes() {
        return maxFileSizeBytes;
    }

    public void setMaxFileSizeBytes(long maxFileSizeBytes) {
        this.maxFileSizeBytes = maxFileSizeBytes;
    }

    public List<String> getAllowedExtensions() {
        return allowedExtensions;
    }

    public void setAllowedExtensions(List<String> allowedExtensions) {
        this.allowedExtensions = allowedExtensions;
    }

    public boolean isEnableDwg() {
        return enableDwg;
    }

    public void setEnableDwg(boolean enableDwg) {
        this.enableDwg = enableDwg;
    }
}
