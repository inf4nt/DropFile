package com.evolution.dropfile.common.dto;

import java.net.URI;
import java.time.Instant;
import java.util.Set;

public record ApiConnectionsDiscoveryLsResponseDTO(String fingerprint,
                                                    Set<URI> address,
                                                    Instant created) {
}
