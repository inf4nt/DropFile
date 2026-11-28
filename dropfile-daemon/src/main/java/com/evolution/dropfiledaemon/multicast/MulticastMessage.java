package com.evolution.dropfiledaemon.multicast;

import java.net.URI;
import java.util.Set;
import java.util.UUID;

public record MulticastMessage(String fingerprint,
                               byte[] payload,
                               byte[] signature) {

    public record MulticastMessagePayload(UUID requestId,
                                          Set<URI> addresses,
                                          long timestamp) {

    }
}
