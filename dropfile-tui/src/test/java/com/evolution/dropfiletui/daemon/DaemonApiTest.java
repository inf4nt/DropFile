package com.evolution.dropfiletui.daemon;

import com.evolution.dropfile.client.DaemonClient;
import com.evolution.dropfile.client.DaemonClientSettings;
import com.evolution.dropfile.common.dto.ApiBatchOperationResult;
import com.evolution.dropfile.store.secret.DaemonSecret;
import com.evolution.dropfile.store.secret.DaemonSecretStore;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

class DaemonApiTest {

    private static class Store implements DaemonSecretStore {

        private DaemonSecret secret = new DaemonSecret(UUID.randomUUID());

        private RuntimeException failure;

        @Override
        public Optional<DaemonSecret> get() {
            if (failure != null) {
                throw failure;
            }
            return Optional.ofNullable(secret);
        }

        @Override
        public DaemonSecret save(DaemonSecret value) {
            secret = value;
            return value;
        }

        @Override
        public DaemonSecret remove() {
            secret = null;
            return null;
        }
    }

    private final Store store = new Store();

    private final List<String> tokens = new ArrayList<>();

    private final HttpClient httpClient = HttpClient.newHttpClient();

    private HttpServer server;

    @AfterEach
    void stop() {
        if (server != null) {
            server.stop(0);
        }
        httpClient.shutdownNow();
    }

    private DaemonApi api(int port, long timeout) {
        DaemonClient client = new DaemonClient(httpClient, new DaemonClientSettings("127.0.0.1", port, timeout),
                store, new ObjectMapper());
        return new DaemonApi(client, new ObjectMapper().findAndRegisterModules());
    }

    private DaemonApi answering(int status, String body, long delayMillis) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            tokens.add(exchange.getRequestHeaders().getFirst("Authorization"));
            try {
                Thread.sleep(delayMillis);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        return api(server.getAddress().getPort(), 1000);
    }

    private DaemonException failureOf(DaemonApi api) {
        return catchThrowableOfType(DaemonException.class, api::info);
    }

    @Test
    void readsTheAnswerAndUsesTheTokenOfTheMoment() throws Exception {
        DaemonApi api = answering(200, "{\"systemInfo\":{\"a\":\"b\"},\"configuration\":{},\"interfaces\":{}}", 0);

        assertThat(api.info().systemInfo()).containsEntry("a", "b");
        store.secret = new DaemonSecret(UUID.randomUUID());
        api.info();

        assertThat(tokens).doesNotHaveDuplicates().hasSize(2)
                .last().isEqualTo("Bearer " + store.secret.daemonToken());
    }

    @Test
    void moreThanAThousandIdsGoInTwoRequestsWithOneResult() throws Exception {
        DaemonApi api = answering(200, "{\"found\":{\"a\":\"a\"},\"notFound\":[\"b\"],\"ambiguous\":{}}", 0);
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < 1001; i++) {
            ids.add("id" + i);
        }

        ApiBatchOperationResult result = api.removeShares(ids);

        assertThat(tokens).hasSize(2);
        assertThat(result.found()).containsKey("a");
        assertThat(result.notFound()).containsExactly("b", "b");
    }

    @Test
    void aQuickShareWithoutAPasswordSendsNone() throws Exception {
        answering(200, "{}", 0);
        server.removeContext("/");
        List<String> bodies = new ArrayList<>();
        server.createContext("/", exchange -> {
            bodies.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] answer = "{}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, answer.length);
            exchange.getResponseBody().write(answer);
            exchange.close();
        });

        api(server.getAddress().getPort(), 1000).quickShare(java.nio.file.Path.of("a.txt"), true, true, null);

        assertThat(bodies).singleElement().asString().contains("\"secret\":null");
    }

    @Test
    void theRowsOfOnePeerAreJoinedAndTheLatestPeerIsTheCurrentOne() throws Exception {
        String row = "{\"remoteFp\":\"%s\",\"address\":\"http://%s.test:1\",\"lastSeen\":\"2027-01-01T10:0%d:00Z\","
                + "\"updated\":\"2027-01-01T10:0%d:00Z\"}";
        DaemonApi api = answering(200, "[" + row.formatted("a", "old", 1, 2) + "," + row.formatted("b", "only", 3, 9)
                + "," + row.formatted("a", "new", 2, 2) + "]", 0);

        List<TrustedPeer> peers = api.trustedOut();

        assertThat(peers).extracting(TrustedPeer::fingerprint).containsExactly("b", "a");
        assertThat(peers).extracting(TrustedPeer::current).containsExactly(true, false);
        assertThat(peers.get(1).address()).isEqualTo("http://new.test:1");
        assertThat(peers.get(1).addresses()).hasSize(2);
    }

    @Test
    void notFoundMeansUnavailable() throws IOException {
        assertThat(failureOf(answering(404, "", 0)))
                .returns(DaemonException.Kind.UNAVAILABLE, DaemonException::kind)
                .hasMessage("The daemon is starting or does not accept the token");
    }

    @Test
    void badRequestIsARefusalWithTheWordsOfTheDaemon() throws IOException {
        assertThat(failureOf(answering(400, "No such file", 0)))
                .returns(DaemonException.Kind.REFUSED, DaemonException::kind)
                .hasMessage("No such file");
    }

    @Test
    void anotherStatusAndAnAnswerThatCannotBeReadAreUnexpected() throws IOException {
        assertThat(failureOf(answering(503, "", 0)))
                .returns(DaemonException.Kind.UNEXPECTED, DaemonException::kind)
                .hasMessage("HTTP status 503");
        server.stop(0);
        assertThat(failureOf(answering(200, "<html>", 0))).hasMessage("The answer of the daemon cannot be read");
    }

    @Test
    void aSlowDaemonIsATimeout() throws IOException {
        assertThat(failureOf(answering(200, "{}", 3000)))
                .returns(DaemonException.Kind.TIMEOUT, DaemonException::kind);
    }

    @Test
    void nothingListeningAndNoTokenMeanThatTheDaemonIsNotRunning() throws IOException {
        int port;
        try (ServerSocket socket = new ServerSocket(0)) {
            port = socket.getLocalPort();
        }
        assertThat(failureOf(api(port, 1000))).hasMessage("The daemon is not running");
        store.secret = null;
        assertThat(failureOf(api(port, 1000))).hasMessage("The daemon is not running");
    }

    @Test
    void aTokenThatCannotBeReadIsSaid() {
        store.failure = new IllegalStateException("broken");

        assertThat(failureOf(api(1, 1000)))
                .returns(DaemonException.Kind.UNAVAILABLE, DaemonException::kind)
                .hasMessage("The daemon token cannot be read: broken");
    }
}
