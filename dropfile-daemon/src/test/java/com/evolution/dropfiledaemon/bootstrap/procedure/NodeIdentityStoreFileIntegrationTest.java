package com.evolution.dropfiledaemon.bootstrap.procedure;

import com.evolution.dropfile.common.crypto.CryptoTunnelChaCha20Poly1305;
import com.evolution.dropfile.common.io.FileHelper;
import com.evolution.dropfile.store.framework.file.CacheableFileKeyValueStore;
import com.evolution.dropfile.store.framework.file.CryptoFileOperations;
import com.evolution.dropfile.store.framework.file.DirectoryProviderImpl;
import com.evolution.dropfile.store.framework.file.FileProvider;
import com.evolution.dropfile.store.framework.file.FileProviderImpl;
import com.evolution.dropfile.store.framework.file.FileSystemOperations;
import com.evolution.dropfile.store.framework.file.JsonSerdeOperations;
import com.evolution.dropfile.store.identity.NodeIdentity;
import com.evolution.dropfile.store.identity.NodeIdentityStore;
import com.evolution.dropfile.store.identity.NodeIdentityStoreCacheable;
import com.evolution.dropfile.store.seed.InstallationSeedBootstrapStore;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.UUID;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.when;

/**
 * Builds {@link NodeIdentityStore} the same way {@code DropFileDaemonConfiguration} does,
 * over a real encrypted file in a temporary directory.
 */
class NodeIdentityStoreFileIntegrationTest {

    private static final String FILE_NAME = ".node.identity.bin";

    @TempDir
    Path secretsDirectory;

    private InstallationSeedBootstrapStore seedStore;

    @BeforeEach
    void before() {
        seedStore = Mockito.mock(InstallationSeedBootstrapStore.class);
        when(seedStore.getRequired()).thenReturn(UUID.randomUUID());
    }

    @Test
    void identityIsStoredEncryptedAndReadBackByANewStoreInstance() throws Exception {
        NodeIdentity identity = new NodeIdentity(new byte[]{1, 2, 3}, new byte[]{4, 5, 6});

        createStore().save(identity);

        // A new store instance has no cache, so this reads the file.
        NodeIdentity read = createStore().getRequired();
        assertThat(Arrays.equals(read.publicKey(), identity.publicKey()), is(true));
        assertThat(Arrays.equals(read.privateKey(), identity.privateKey()), is(true));

        byte[] fileContent = Files.readAllBytes(secretsDirectory.resolve(FILE_NAME));
        String asText = new String(fileContent, java.nio.charset.StandardCharsets.ISO_8859_1);
        assertThat("file must not contain the JSON field names", asText.contains("publicKey"), is(false));
    }

    @Test
    void corruptedFileMakesGetFailInsteadOfReturningEmpty() throws Exception {
        createStore().save(new NodeIdentity(new byte[]{1}, new byte[]{2}));
        Files.write(secretsDirectory.resolve(FILE_NAME), new byte[]{9, 9, 9, 9, 9, 9, 9, 9, 9, 9, 9, 9, 9, 9, 9, 9});

        NodeIdentityStore store = createStore();

        assertThrows(Exception.class, store::get);
    }

    @Test
    void procedureFailsOnCorruptedFileAndLeavesItUntouched() throws Exception {
        createStore().save(new NodeIdentity(new byte[]{1}, new byte[]{2}));
        Path file = secretsDirectory.resolve(FILE_NAME);
        byte[] corrupted = new byte[]{9, 9, 9, 9, 9, 9, 9, 9, 9, 9, 9, 9, 9, 9, 9, 9};
        Files.write(file, corrupted);

        NodeIdentityStoreInitializationProcedure procedure =
                new NodeIdentityStoreInitializationProcedure(createStore());

        assertThrows(Exception.class, procedure::init);
        assertThat(Arrays.equals(Files.readAllBytes(file), corrupted), is(true));
    }

    @Test
    void procedureCreatesIdentityOnceAndKeepsItOnSecondRun() throws Exception {
        NodeIdentityStoreInitializationProcedure first =
                new NodeIdentityStoreInitializationProcedure(createStore());
        first.init();
        NodeIdentity created = createStore().getRequired();

        new NodeIdentityStoreInitializationProcedure(createStore()).init();

        NodeIdentity afterSecondRun = createStore().getRequired();
        assertThat(Arrays.equals(created.publicKey(), afterSecondRun.publicKey()), is(true));
        assertThat(Arrays.equals(created.privateKey(), afterSecondRun.privateKey()), is(true));
    }

    private NodeIdentityStore createStore() throws Exception {
        // The daemon creates an empty file for every FileProvider bean at startup (FileProviderApplicationInitializationPhase).
        Path file = secretsDirectory.resolve(FILE_NAME);
        if (Files.notExists(file)) {
            Files.createFile(file);
        }
        FileProvider fileProvider = new FileProviderImpl(
                new DirectoryProviderImpl(secretsDirectory),
                Path.of(FILE_NAME)
        );
        CryptoFileOperations fileOperations = new CryptoFileOperations(
                new FileSystemOperations(new FileHelper()),
                new CryptoTunnelChaCha20Poly1305(),
                seedStore
        );
        return new NodeIdentityStoreCacheable(
                new CacheableFileKeyValueStore<>(
                        fileProvider,
                        fileOperations,
                        new JsonSerdeOperations<>(new ObjectMapper(), NodeIdentity.class)
                )
        );
    }
}
