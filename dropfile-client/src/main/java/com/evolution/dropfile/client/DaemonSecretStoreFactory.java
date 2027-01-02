package com.evolution.dropfile.client;

import com.evolution.dropfile.common.crypto.CryptoTunnelChaCha20Poly1305;
import com.evolution.dropfile.common.io.FileHelper;
import com.evolution.dropfile.store.framework.file.CryptoFileOperations;
import com.evolution.dropfile.store.framework.file.DirectoryProviderImpl;
import com.evolution.dropfile.store.framework.file.FileKeyValueStore;
import com.evolution.dropfile.store.framework.file.FileProviderImpl;
import com.evolution.dropfile.store.framework.file.FileSystemOperations;
import com.evolution.dropfile.store.framework.file.JsonSerdeOperations;
import com.evolution.dropfile.store.secret.DaemonSecret;
import com.evolution.dropfile.store.secret.DaemonSecretStore;
import com.evolution.dropfile.store.secret.DefaultDaemonSecretStore;
import com.evolution.dropfile.store.seed.InstallationSeedBootstrapStore;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.UUID;

/** The store of the daemon token as the clients of the daemon read it. */
public class DaemonSecretStoreFactory {

    public static DaemonSecretStore create(Path secretsDirectory, Path seedDirectory, ObjectMapper objectMapper) {
        FileSystemOperations fileOperations = new FileSystemOperations(new FileHelper());
        InstallationSeedBootstrapStore seedStore = new ClientInstallationSeedStore(
                new FileKeyValueStore<>(
                        new FileProviderImpl(new DirectoryProviderImpl(seedDirectory), Paths.get(".installation.json")),
                        fileOperations,
                        new JsonSerdeOperations<>(objectMapper, UUID.class)
                ),
                seedDirectory
        );
        return new DefaultDaemonSecretStore(new FileKeyValueStore<>(
                new FileProviderImpl(new DirectoryProviderImpl(secretsDirectory), Paths.get(".daemon.bin")),
                new CryptoFileOperations(fileOperations, new CryptoTunnelChaCha20Poly1305(), seedStore),
                new JsonSerdeOperations<>(objectMapper, DaemonSecret.class)
        ));
    }
}
