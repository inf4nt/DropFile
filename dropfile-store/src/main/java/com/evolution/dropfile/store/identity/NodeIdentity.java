package com.evolution.dropfile.store.identity;

import java.util.Objects;

public record NodeIdentity(byte[] publicKey,
                           byte[] privateKey) {

    public NodeIdentity {
        Objects.requireNonNull(publicKey);
        Objects.requireNonNull(privateKey);
    }
}
