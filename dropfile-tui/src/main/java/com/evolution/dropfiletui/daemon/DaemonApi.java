package com.evolution.dropfiletui.daemon;

import java.util.stream.Collectors;
import java.util.Comparator;
import com.evolution.dropfile.client.DaemonClient;
import com.evolution.dropfile.common.CriteriaEnvelope;
import com.evolution.dropfile.common.dto.ApiBatchOperationResult;
import com.evolution.dropfile.common.dto.ApiConnectionsBrowseGetResponseDTO;
import com.evolution.dropfile.common.dto.ApiConnectionsBrowseLsResponseDTO;
import com.evolution.dropfile.common.dto.ApiDownloadLsDTO;
import com.evolution.dropfile.common.dto.ApiConnectionsDiscoveryLsResponseDTO;
import com.evolution.dropfile.common.dto.HandshakeApiTrustInResponseDTO;
import com.evolution.dropfile.common.dto.TunnelTrafficResponseDTO;
import com.evolution.dropfile.common.dto.ApiConnectionsAccessInfoResponseDTO;
import com.evolution.dropfile.common.dto.ApiQuickShareLsResponseDTO;
import com.evolution.dropfile.common.dto.HandshakeApiTrustOutResponseDTO;
import com.evolution.dropfile.common.dto.ApiConnectionsShareLsResponseDTO;
import com.evolution.dropfile.common.dto.DaemonInfoResponseDTO;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.ConnectException;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;

/**
 * The calls of the control plane with typed answers. Every method blocks: only for background threads.
 */
public class DaemonApi {

    private static final int MAX_IDS = 1000;

    private static final String NOT_RUNNING = "The daemon is not running";

    private interface Request {
        HttpResponse<byte[]> send() throws IOException;
    }

    private interface BatchRequest {
        HttpResponse<byte[]> send(List<String> ids) throws IOException;
    }

    private final DaemonClient client;

    private final ObjectMapper objectMapper;

    public DaemonApi(DaemonClient client, ObjectMapper objectMapper) {
        this.client = client;
        this.objectMapper = objectMapper;
    }

    public DaemonInfoResponseDTO info() throws DaemonException {
        return read(call(client::daemonInfo), new TypeReference<>() {
        });
    }

    /** Never named shutdown: Spring would call a method of that name when the program ends. */
    public void shutdownDaemon() throws DaemonException {
        call(client::daemonShutdown);
    }

    public void resetCaches() throws DaemonException {
        call(client::daemonCacheReset);
    }

    public void collectGarbage() throws DaemonException {
        call(client::daemonGarbageCollector);
    }

    public List<ApiConnectionsShareLsResponseDTO> shares() throws DaemonException {
        return read(call(client::connectionsShareLs), new TypeReference<>() {
        });
    }

    /**
     * @param alias         null: the daemon takes the file name
     * @param timeoutMillis null: the limit of the daemon
     */
    public void share(Path file, String alias, Long timeoutMillis) throws DaemonException {
        call(() -> client.connectionsShareAdd(file.toAbsolutePath().toString(), alias, timeoutMillis));
    }

    public ApiBatchOperationResult removeShares(Collection<String> ids) throws DaemonException {
        return batches(ids, part -> client.connectionsShareRm(CriteriaEnvelope.map(part)));
    }

    public void removeAllShares() throws DaemonException {
        call(client::connectionsShareRmAll);
    }

    public List<ApiQuickShareLsResponseDTO> quickShares() throws DaemonException {
        return read(call(client::quickShareLs), new TypeReference<>() {
        });
    }

    /** @param password null: the daemon makes one */
    public ApiQuickShareLsResponseDTO quickShare(Path path, boolean singleUse, boolean secure, String password)
            throws DaemonException {
        return read(call(() -> client.quickShareAdd(path.toAbsolutePath().toString(), singleUse, secure, password)),
                new TypeReference<>() {
                });
    }

    public ApiBatchOperationResult removeQuickShares(Collection<String> ids) throws DaemonException {
        return batches(ids, part -> client.quickShareRm(CriteriaEnvelope.map(part)));
    }

    public void removeAllQuickShares() throws DaemonException {
        call(client::quickShareRmAll);
    }

    public List<ApiConnectionsAccessInfoResponseDTO> accessKeys() throws DaemonException {
        return read(call(client::connectionsAccessLs), new TypeReference<>() {
        });
    }

    /** A key of the usual kind: for one connection. */
    public ApiConnectionsAccessInfoResponseDTO generateAccessKey() throws DaemonException {
        return read(call(() -> client.connectionsAccessGenerate(false)), new TypeReference<>() {
        });
    }

    public ApiBatchOperationResult removeAccessKeys(Collection<String> ids) throws DaemonException {
        return batches(ids, part -> client.connectionsAccessRm(CriteriaEnvelope.map(part)));
    }

    public void removeAllAccessKeys() throws DaemonException {
        call(client::connectionsAccessRmAll);
    }

    /** The daemon sends one row per address; the rows of one peer are joined. */
    public List<TrustedPeer> trustedOut() throws DaemonException {
        List<HandshakeApiTrustOutResponseDTO> rows = read(call(client::getTrustOut), new TypeReference<>() {
        });
        List<List<HandshakeApiTrustOutResponseDTO>> peers = rows.stream()
                .sorted(Comparator.comparing(HandshakeApiTrustOutResponseDTO::lastSeen).reversed())
                .collect(Collectors.groupingBy(HandshakeApiTrustOutResponseDTO::remoteFp, LinkedHashMap::new,
                        Collectors.toList()))
                .values().stream()
                .sorted(Comparator.comparing((List<HandshakeApiTrustOutResponseDTO> peer) -> peer.getFirst().updated())
                        .reversed())
                .toList();
        List<TrustedPeer> result = new ArrayList<>();
        for (List<HandshakeApiTrustOutResponseDTO> peer : peers) {
            result.add(new TrustedPeer(peer.getFirst().remoteFp(), result.isEmpty(), List.copyOf(peer)));
        }
        return result;
    }

    /** Connects to a new peer with the access key it gave. */
    public void connect(String address, String accessKey) throws DaemonException {
        call(() -> client.handshake(address, accessKey));
    }

    /** Adds an address to a peer that is trusted already. */
    public void connectKnown(String address, String fingerprint) throws DaemonException {
        call(() -> client.handshakeExtend(address, new CriteriaEnvelope(fingerprint)));
    }

    public void connectCurrent(String address) throws DaemonException {
        call(() -> client.handshakeExtendCurrent(address));
    }

    public void reconnect(String fingerprint) throws DaemonException {
        call(() -> client.handshakeReconnectFingerprint(new CriteriaEnvelope(fingerprint)));
    }

    public void disconnect(String fingerprint) throws DaemonException {
        call(() -> client.handshakeDisconnect(new CriteriaEnvelope(fingerprint)));
    }

    public void disconnectAll() throws DaemonException {
        call(client::handshakeDisconnectAll);
    }

    public void ping(String fingerprint) throws DaemonException {
        call(() -> client.connectionsTunnelPing(new CriteriaEnvelope(fingerprint)));
    }

    /** The files the current peer shares. */
    public List<ApiConnectionsBrowseLsResponseDTO> remoteFiles() throws DaemonException {
        return read(call(() -> client.connectionsBrowseLs(List.of())), new TypeReference<>() {
        });
    }

    /** @param fileName null: the name the peer gave the file */
    public ApiConnectionsBrowseGetResponseDTO download(String fileId, String fileName) throws DaemonException {
        return read(call(() -> client.connectionsBrowseGet(new CriteriaEnvelope(fileId), fileName)),
                new TypeReference<>() {
                });
    }

    /** All downloads, there is no limit. */
    public List<ApiDownloadLsDTO.Response> downloads() throws DaemonException {
        return read(call(() -> client.connectionsDownloadLs(null, null)), new TypeReference<>() {
        });
    }

    public ApiBatchOperationResult killDownloads(Collection<String> operations) throws DaemonException {
        return batches(operations, part -> client.connectionsDownloadKill(CriteriaEnvelope.map(part)));
    }

    public void killAllDownloads() throws DaemonException {
        call(client::connectionsDownloadKillAll);
    }

    /** The peers that connected to this machine. */
    public List<HandshakeApiTrustInResponseDTO> trustedIn() throws DaemonException {
        return read(call(client::getTrustIn), new TypeReference<>() {
        });
    }

    public void revoke(String fingerprint) throws DaemonException {
        call(() -> client.handshakeRevoke(new CriteriaEnvelope(fingerprint)));
    }

    public void revokeAll() throws DaemonException {
        call(client::handshakeRevokeAll);
    }

    public List<ApiConnectionsDiscoveryLsResponseDTO> discovered() throws DaemonException {
        return read(call(client::connectionsDiscoveryLs), new TypeReference<>() {
        });
    }

    public List<TunnelTrafficResponseDTO> traffic() throws DaemonException {
        return read(call(client::connectionsTraffic), new TypeReference<>() {
        });
    }

    /** One request holds at most 1000 ids; the answers are put together. */
    private ApiBatchOperationResult batches(Collection<String> ids, BatchRequest request) throws DaemonException {
        List<String> all = new ArrayList<>(ids);
        Map<String, String> found = new LinkedHashMap<>();
        Collection<String> notFound = new ArrayList<>();
        Map<String, List<String>> ambiguous = new LinkedHashMap<>();
        for (int from = 0; from < all.size(); from += MAX_IDS) {
            List<String> part = all.subList(from, Math.min(all.size(), from + MAX_IDS));
            ApiBatchOperationResult result = read(call(() -> request.send(part)), new TypeReference<>() {
            });
            if (result.found() != null) {
                found.putAll(result.found());
            }
            if (result.notFound() != null) {
                notFound.addAll(result.notFound());
            }
            if (result.ambiguous() != null) {
                ambiguous.putAll(result.ambiguous());
            }
        }
        return new ApiBatchOperationResult(found, notFound, ambiguous);
    }

    private byte[] call(Request request) throws DaemonException {
        HttpResponse<byte[]> response;
        try {
            response = request.send();
        } catch (ConnectException | HttpConnectTimeoutException | NoSuchElementException e) {
            throw new DaemonException(DaemonException.Kind.UNAVAILABLE, NOT_RUNNING, e);
        } catch (IOException e) {
            if (e.getCause() instanceof HttpTimeoutException) {
                throw new DaemonException(DaemonException.Kind.TIMEOUT,
                        "The daemon did not answer in time. It may still be working on the request", e);
            }
            throw new DaemonException(DaemonException.Kind.UNEXPECTED, e.getMessage(), e);
        } catch (RuntimeException e) {
            throw new DaemonException(DaemonException.Kind.UNAVAILABLE,
                    "The daemon token cannot be read: " + e.getMessage(), e);
        }
        int status = response.statusCode();
        if (status == 200) {
            return response.body();
        }
        if (status == 404) {
            throw new DaemonException(DaemonException.Kind.UNAVAILABLE,
                    "The daemon is starting or does not accept the token", null);
        }
        String answer = response.body() == null ? "" : new String(response.body(), StandardCharsets.UTF_8).strip();
        if (status == 400) {
            throw new DaemonException(DaemonException.Kind.REFUSED,
                    answer.isEmpty() ? "The daemon refused without a reason" : answer, null);
        }
        throw new DaemonException(DaemonException.Kind.UNEXPECTED,
                "HTTP status " + status + (answer.isEmpty() ? "" : " " + answer), null);
    }

    private <T> T read(byte[] body, TypeReference<T> type) throws DaemonException {
        try {
            return objectMapper.readValue(body, type);
        } catch (IOException e) {
            throw new DaemonException(DaemonException.Kind.UNEXPECTED, "The answer of the daemon cannot be read", e);
        }
    }
}
