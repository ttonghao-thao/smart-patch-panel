package com.smartpatch.panel.model.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.util.List;

public record CadCandidateDeletion(@NotNull @Positive Long reviewVersion,
    @NotEmpty @Size(max = 500) List<@NotNull @Valid Item> items) {

    public enum Kind { ROOM, POINT }

    public record Item(@NotNull Kind kind, @NotNull @Positive Long id) { }
}
