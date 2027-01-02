package com.evolution.dropfile.client;

import com.evolution.dropfile.common.io.FileHelper;
import com.evolution.dropfile.store.framework.file.CacheableFileKeyValueStore;
import com.evolution.dropfile.store.framework.file.DirectoryProviderImpl;
import com.evolution.dropfile.store.framework.file.FileProviderImpl;
import com.evolution.dropfile.store.framework.file.FileSystemOperations;
import com.evolution.dropfile.store.framework.file.JsonSerdeOperations;
import com.evolution.dropfile.store.secret.DaemonSecret;
import com.evolution.dropfile.store.secret.DaemonSecretStore;
import com.evolution.dropfile.store.seed.InstallationSeedBootstrapStoreCacheable;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DaemonSecretStoreFactoryTest {

    @TempDir
    Path folder;

    /** The daemon creates both files and the seed on its first start. */
    private void writeSeed() throws IOException {
        Files.createFile(folder.resolve(".installation.json"));
        Files.createFile(folder.resolve(".daemon.bin"));
        new InstallationSeedBootstrapStoreCacheable(new CacheableFileKeyValueStore<>(
                new FileProviderImpl(new DirectoryProviderImpl(folder), Paths.get(".installation.json")),
                new FileSystemOperations(new FileHelper()),
                new JsonSerdeOperations<>(new ObjectMapper(), UUID.class)
        )).save(UUID.randomUUID());
    }

    @Test
    void aSecondStoreReadsTheSavedToken() throws IOException {
        DaemonSecret secret = new DaemonSecret(UUID.randomUUID());
        writeSeed();
        DaemonSecretStoreFactory.create(folder, folder, new ObjectMapper()).save(secret);

        assertThat(DaemonSecretStoreFactory.create(folder, folder, new ObjectMapper()).get()).contains(secret);
    }

    @Test
    void aSeedThatAppearsLaterIsSeen() throws IOException {
        DaemonSecret secret = new DaemonSecret(UUID.randomUUID());
        writeSeed();
        DaemonSecretStoreFactory.create(folder, folder, new ObjectMapper()).save(secret);
        Path seed = folder.resolve(".installation.json");
        Path aside = Files.move(seed, folder.resolve("aside"));
        DaemonSecretStore longLiving = DaemonSecretStoreFactory.create(folder, folder, new ObjectMapper());
        assertThatThrownBy(longLiving::get).hasStackTraceContaining("There is no installation seed");

        Files.move(aside, seed);

        assertThat(longLiving.get()).contains(secret);
    }

    @Test
    void readingAnEmptyOrMissingFolderCreatesNothing() {
        Path missing = folder.resolve("missing");

        assertThat(DaemonSecretStoreFactory.create(folder, folder, new ObjectMapper()).get()).isEmpty();
        assertThat(DaemonSecretStoreFactory.create(missing, missing, new ObjectMapper()).get()).isEmpty();

        assertThat(folder).isEmptyDirectory();
        assertThat(Files.exists(missing)).isFalse();
    }
}
