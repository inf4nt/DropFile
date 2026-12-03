package com.evolution.dropfile.common.dto;

import jakarta.annotation.Nullable;

import java.time.Instant;
import java.util.UUID;

public record HandshakeApiTrustInResponseDTO(String remoteFp,
                                             String currentFp,
                                             @Nullable UUID sessionId,
                                             Instant created,
                                             Instant updated) {
}
