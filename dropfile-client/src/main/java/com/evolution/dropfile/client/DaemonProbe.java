package com.evolution.dropfile.client;

import com.evolution.dropfile.common.CommonUtils;
import com.evolution.dropfile.store.secret.DaemonSecret;
import com.evolution.dropfile.store.secret.DaemonSecretStore;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.ConnectException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Optional;

/** Finds out whether the daemon can be used. */
public class DaemonProbe {

    private static final Duration TIMEOUT = Duration.ofSeconds(3);

    private final HttpClient httpClient;

    private final DaemonClientSettings settings;

    private final DaemonSecretStore secretStore;

    public DaemonProbe(HttpClient httpClient, DaemonClientSettings settings, DaemonSecretStore secretStore,
                       ObjectMapper objectMapper) {
        this.httpClient = httpClient;
        this.settings = settings;
        this.secretStore = secretStore;
    }

    /** Blocks for at most 3 seconds and never throws. */
    public DaemonStatus check() {
        Optional<DaemonSecret> secret;
        try {
            secret = secretStore.get();
        } catch (RuntimeException e) {
            return new DaemonStatus(DaemonState.TOKEN_UNREADABLE, String.valueOf(e.getMessage()));
        }
        if (secret.isEmpty()) {
            return listens()
                    ? new DaemonStatus(DaemonState.REJECTED, "This installation has no token yet")
                    : new DaemonStatus(DaemonState.NOT_RUNNING, "");
        }
        return ping(secret.get());
    }

    private boolean listens() {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(settings.host(), settings.port()), (int) TIMEOUT.toMillis());
            return true;
        } catch (IOException | IllegalArgumentException _) {
            return false;
        }
    }

    private DaemonStatus ping(DaemonSecret secret) {
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(CommonUtils.toURI(settings.host(), settings.port()).resolve("/api/daemon/ping"))
                    .header("Authorization", "Bearer " + secret.daemonToken())
                    .timeout(TIMEOUT)
                    .GET()
                    .build();
            int status = httpClient.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
            return status == 200
                    ? new DaemonStatus(DaemonState.RUNNING, "")
                    : new DaemonStatus(DaemonState.REJECTED, "HTTP status " + status);
        } catch (ConnectException _) {
            return new DaemonStatus(DaemonState.NOT_RUNNING, "");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new DaemonStatus(DaemonState.NO_ANSWER, "The check was interrupted");
        } catch (IOException | RuntimeException e) {
            return new DaemonStatus(DaemonState.NO_ANSWER, String.valueOf(e.getMessage()));
        }
    }
}
