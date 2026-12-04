package com.finsight.sandbox.dto;

import jakarta.validation.constraints.NotBlank;

public record CompileDraftRequest(
        @NotBlank(message = "suggestedRule text is required")
        String suggestedRule,
        String sourceReference
) {}
