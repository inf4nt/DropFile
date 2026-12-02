package com.evolution.dropfiledaemon.discovery;

import java.net.URI;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

public record DiscoveryMulticastMessage(String fingerprint,
                                        byte[] payload,
                                        byte[] signature) {

    public DiscoveryMulticastMessage {
        Objects.requireNonNull(fingerprint, "fingerprint must not be null");
        Objects.requireNonNull(payload, "payload must not be null");
        Objects.requireNonNull(signature, "signature must not be null");
    }

    public record DiscoveryMulticastMessagePayload(UUID requestId,
                                                   Set<URI> addresses,
                                                   long timestamp) {

        public DiscoveryMulticastMessagePayload {
            Objects.requireNonNull(requestId, "requestId must not be null");
            Objects.requireNonNull(addresses, "addresses must not be null");
        }
    }
}
