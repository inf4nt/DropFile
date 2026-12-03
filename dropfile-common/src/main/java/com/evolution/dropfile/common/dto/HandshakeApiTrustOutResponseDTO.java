package com.evolution.dropfile.common.dto;

import jakarta.annotation.Nullable;

import java.net.URI;
import java.time.Instant;
import java.util.UUID;

public record HandshakeApiTrustOutResponseDTO(String remoteFp,
                                              String remoteNodeFp,
                                              String currentFp,
                                              @Nullable UUID sessionId,
                                              URI address,
                                              Instant lastSeen,
                                              Instant created,
                                              Instant system,
                                              Instant updated) {

}
