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
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class DaemonProbeTest {

    @TempDir
    Path folder;

    private final HttpClient httpClient = HttpClient.newHttpClient();

    private HttpServer server;

    @AfterEach
    void stop() {
        if (server != null) {
            server.stop(0);
        }
        httpClient.shutdownNow();
    }

    private int serve(int status) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/daemon/ping", exchange -> {
            exchange.sendResponseHeaders(status, -1);
            exchange.close();
        });
        server.start();
        return server.getAddress().getPort();
    }

    private int freePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }

    private DaemonSecretStore store() {
        return DaemonSecretStoreFactory.create(folder, folder, new ObjectMapper());
    }

    private DaemonSecretStore storeWithToken() throws IOException {
        Files.createFile(folder.resolve(".installation.json"));
        Files.createFile(folder.resolve(".daemon.bin"));
        new InstallationSeedBootstrapStoreCacheable(new CacheableFileKeyValueStore<>(
                new FileProviderImpl(new DirectoryProviderImpl(folder), Paths.get(".installation.json")),
                new FileSystemOperations(new FileHelper()),
                new JsonSerdeOperations<>(new ObjectMapper(), UUID.class)
        )).save(UUID.randomUUID());
        DaemonSecretStore store = store();
        store.save(new DaemonSecret(UUID.randomUUID()));
        return store;
    }

    private DaemonState check(int port, DaemonSecretStore store) {
        return new DaemonProbe(httpClient, new DaemonClientSettings("127.0.0.1", port, 1000), store,
                new ObjectMapper()).check().state();
    }

    @Test
    void anAcceptedTokenMeansRunning() throws IOException {
        assertThat(check(serve(200), storeWithToken())).isEqualTo(DaemonState.RUNNING);
    }

    @Test
    void anotherAnswerMeansRejected() throws IOException {
        assertThat(check(serve(404), storeWithToken())).isEqualTo(DaemonState.REJECTED);
    }

    @Test
    void nothingListeningMeansNotRunningWithAndWithoutAToken() throws IOException {
        assertThat(check(freePort(), store())).isEqualTo(DaemonState.NOT_RUNNING);
        assertThat(check(freePort(), storeWithToken())).isEqualTo(DaemonState.NOT_RUNNING);
    }

    @Test
    void aListenerWhileThereIsNoTokenMeansRejected() throws IOException {
        assertThat(check(serve(200), store())).isEqualTo(DaemonState.REJECTED);
    }

    @Test
    void aTokenFileThatCannotBeDecryptedIsSaid() throws IOException {
        storeWithToken();
        Files.writeString(folder.resolve(".daemon.bin"), "not-an-encrypted-token");

        assertThat(check(freePort(), store())).isEqualTo(DaemonState.TOKEN_UNREADABLE);
    }
}
