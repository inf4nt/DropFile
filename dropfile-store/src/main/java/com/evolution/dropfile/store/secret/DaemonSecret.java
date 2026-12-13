package com.evolution.dropfile.store.secret;

import java.util.Objects;
import java.util.UUID;

public record DaemonSecret(UUID daemonToken) {

    public DaemonSecret {
        Objects.requireNonNull(daemonToken);
    }
}
