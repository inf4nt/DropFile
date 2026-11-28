package com.evolution.dropfiledaemon.discovery.store;

import java.net.URI;
import java.time.Instant;
import java.util.Objects;
import java.util.Set;

public record DiscoveryPeer(Set<URI> address, Instant created) {
    public DiscoveryPeer {
        address = Set.copyOf(Objects.requireNonNull(address));
        Objects.requireNonNull(created);
    }
}
