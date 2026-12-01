package com.smartpatch.panel.model.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;

public record CadRecognitionAdoption(@NotNull @Positive Long reviewVersion, @NotNull UUID parseToken,
    @NotEmpty @Size(max = 500) List<@NotNull @Valid Choice> choices) {

    public enum Kind { SHEET, ROOM, POINT }
    public enum Decision { ADD, UPDATE, REMOVE, KEEP }

    public record Choice(@NotBlank @Size(max = 128) String sheetKey, @NotNull Kind kind,
        @NotBlank @Size(max = 128) String key, @NotNull Decision decision) { }
}
