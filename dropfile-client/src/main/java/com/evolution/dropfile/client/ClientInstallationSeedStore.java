package com.evolution.dropfile.client;

import com.evolution.dropfile.store.framework.KeyValueStore;
import com.evolution.dropfile.store.framework.bootstrap.DefaultBootstrapStore;
import com.evolution.dropfile.store.seed.InstallationSeedBootstrapStore;

import java.nio.file.Path;
import java.util.UUID;

/**
 * Reads the seed from its file each time. The daemon may create it while a client runs, so a client must not
 * remember that there was none.
 */
class ClientInstallationSeedStore extends DefaultBootstrapStore<UUID> implements InstallationSeedBootstrapStore {

    private final Path directory;

    ClientInstallationSeedStore(KeyValueStore<UUID> store, Path directory) {
        super(store);
        this.directory = directory;
    }

    @Override
    public UUID getRequired() {
        return get().orElseThrow(() -> new IllegalStateException(
                "There is no installation seed (.installation.json) in " + directory));
    }
}