package com.evolution.dropfiledaemon.discovery;

import java.net.URI;
import java.util.Set;
import java.util.UUID;

public record DiscoveryMulticastMessage(String fingerprint,
                                        byte[] payload,
                                        byte[] signature) {

    public record DiscoveryMulticastMessagePayload(UUID requestId,
                                                   Set<URI> addresses,
                                                   long timestamp) {

    }
}
