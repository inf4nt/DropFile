package com.evolution.dropfile.client;

import com.evolution.dropfile.common.CriteriaEnvelope;
import com.evolution.dropfile.store.framework.RuntimeKeyValueStore;
import com.evolution.dropfile.store.secret.DaemonSecret;
import com.evolution.dropfile.store.secret.DaemonSecretStore;
import com.evolution.dropfile.store.secret.DefaultDaemonSecretStore;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.ConnectException;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DaemonClientTest {

    private record Request(String method, String path, String authorization, String timeout, String body) {
    }

    private final List<Request> requests = new ArrayList<>();

    private final DaemonSecretStore store = new DefaultDaemonSecretStore(new RuntimeKeyValueStore<>());

    private final HttpClient httpClient = HttpClient.newHttpClient();

    private volatile int status = 200;

    private volatile long delayMillis;

    private HttpServer server;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            synchronized (requests) {
                requests.add(new Request(exchange.getRequestMethod(), exchange.getRequestURI().getPath(),
                        exchange.getRequestHeaders().getFirst("Authorization"),
                        exchange.getRequestHeaders().getFirst("X-Timeout-Ms"),
                        new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
            }
            try {
                Thread.sleep(delayMillis);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            exchange.sendResponseHeaders(status, -1);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        httpClient.shutdownNow();
        server.stop(0);
    }

    private DaemonClient client(int port, long timeout) {
        return new DaemonClient(httpClient, new DaemonClientSettings("127.0.0.1", port, timeout), store,
                new ObjectMapper());
    }

    private DaemonClient client() {
        return client(server.getAddress().getPort(), 5_000);
    }

    @Test
    void readsTheTokenForEveryRequest() throws IOException {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        DaemonClient client = client();

        store.save(new DaemonSecret(first));
        client.daemonPing();
        store.save(new DaemonSecret(second));
        client.daemonPing();

        assertThat(requests).extracting(Request::authorization)
                .containsExactly("Bearer " + first, "Bearer " + second);
    }

    @Test
    void sendsMethodPathBodyAndTimeout() throws IOException {
        store.save(new DaemonSecret(UUID.randomUUID()));
        DaemonClient client = client();

        client.getTrustIn();
        client.handshakeDisconnectAll();
        client.handshakeRevoke(new CriteriaEnvelope("abc"));
        client.connectionsShareRmAll();
        client.connectionsShareRm(List.of(new CriteriaEnvelope("abc")));
        client.connectionsShareAdd("/tmp/a", "a", 1234L);

        assertThat(requests).extracting(Request::method)
                .containsExactly("GET", "POST", "POST", "DELETE", "DELETE", "POST");
        assertThat(requests).extracting(Request::body)
                .element(2).asString().contains("abc");
        assertThat(requests.get(4).body()).contains("abc");
        assertThat(requests.get(5).timeout()).isEqualTo("1234");
        assertThat(requests.subList(0, 5)).extracting(Request::timeout).containsOnlyNulls();
    }

    @Test
    void refusalsAreAnswersNotExceptions() throws IOException {
        store.save(new DaemonSecret(UUID.randomUUID()));
        status = 404;
        HttpResponse<byte[]> response = client().daemonPing();
        assertThat(response.statusCode()).isEqualTo(404);
        status = 400;
        assertThat(client().daemonPing().statusCode()).isEqualTo(400);
    }

    @Test
    void closedPortMissingTokenAndTimeoutKeepTheirMessages() {
        assertThatThrownBy(() -> client().daemonPing())
                .isInstanceOf(NoSuchElementException.class)
                .hasMessageStartingWith("Is daemon running? Unable to get daemon token");

        store.save(new DaemonSecret(UUID.randomUUID()));
        int port = server.getAddress().getPort();
        delayMillis = 2_000;
        assertThatThrownBy(() -> client(port, 200).daemonPing())
                .isInstanceOf(IOException.class)
                .hasMessageStartingWith("I/O error during daemon client call GET");

        server.stop(0);
        assertThatThrownBy(() -> client(port, 5_000).daemonPing())
                .isInstanceOf(ConnectException.class)
                .hasMessageStartingWith("Is daemon running? Daemon is not running or unreachable GET");
    }
}
