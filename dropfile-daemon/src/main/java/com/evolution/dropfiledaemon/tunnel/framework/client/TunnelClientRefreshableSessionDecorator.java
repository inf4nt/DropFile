package com.evolution.dropfiledaemon.tunnel.framework.client;

import com.evolution.dropfile.common.CommonUtils;
import com.evolution.dropfile.common.LockableOperation;
import com.evolution.dropfile.common.Purgeable;
import com.evolution.dropfile.common.ThrowableUtils;
import com.evolution.dropfiledaemon.facade.ApiHandshakeFacade;
import com.evolution.dropfiledaemon.handshake.store.api.HandshakeSessionOutStore;
import com.evolution.dropfiledaemon.handshake.store.api.HandshakeTrustedOutStore;
import com.evolution.dropfiledaemon.tunnel.framework.TunnelClient;
import com.evolution.dropfiledaemon.tunnel.framework.exception.TunnelClientProtocolException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

@Slf4j
@Component
public class TunnelClientRefreshableSessionDecorator implements TunnelClient, Purgeable {

    // TODO create an env var
    private static final Duration SESSION_TTL = Duration.ofHours(1);

    private final Map<String, SuspectedSessionEnvelope> suspectSessions = new ConcurrentHashMap<>();

    private final TunnelClient tunnelClient;

    private final ApiHandshakeFacade apiHandshakeFacade;

    private final HandshakeTrustedOutStore handshakeTrustedOutStore;

    private final HandshakeSessionOutStore handshakeSessionOutStore;

    private final LockableOperation lockableOperationSessionRefresh;

    public TunnelClientRefreshableSessionDecorator(TunnelClient tunnelClient,
                                                   ApiHandshakeFacade apiHandshakeFacade,
                                                   HandshakeTrustedOutStore handshakeTrustedOutStore,
                                                   HandshakeSessionOutStore handshakeSessionOutStore) {
        this.tunnelClient = tunnelClient;
        this.apiHandshakeFacade = apiHandshakeFacade;
        this.handshakeTrustedOutStore = handshakeTrustedOutStore;
        this.handshakeSessionOutStore = handshakeSessionOutStore;
        this.lockableOperationSessionRefresh = new LockableOperation(
                fingerprint -> this.handshakeTrustedOutStore.get(fingerprint).isEmpty()
        );
    }

    @Override
    public void purge() {
        suspectSessions.keySet().removeIf(fingerprint -> handshakeTrustedOutStore.get(fingerprint).isEmpty());
        lockableOperationSessionRefresh.purge();
    }

    @Override
    public InputStream stream(Request request) throws IOException {
        String fingerprint = request.getFingerprint();

        try {
            if (isSessionHasToBeRefreshed(fingerprint)) {
                refreshSession(fingerprint);
            }
        } catch (Exception refreshSessionException) {
            throw new IOException(
                    "Failed to process tunnel request for fingerprint %s command %s due to session refresh failure"
                            .formatted(fingerprint, request.getCommand()),
                    refreshSessionException
            );
        }

        // The failure is dated by the moment the request was sent, not by the moment the error arrived. A request sent
        // with the old keys can fail after another thread has already switched the session; dating it by its arrival
        // would mark the new session as suspect and trigger a refresh that breaks the requests of the other threads.
        Instant sentAt = Instant.now();
        try {
            InputStream stream = tunnelClient.stream(request);
            clearResolvedSuspect(fingerprint);
            return stream;
        } catch (TunnelClientProtocolException tunnelException) {
            if (ThrowableUtils.checkThrowable(tunnelException, InterruptedException.class)) {
                throw tunnelException;
            }

            log.debug("Tunnel request for fingerprint {} command {} failed, marking session as suspect and attempting refresh. Exception {}",
                    fingerprint, request.getCommand(), tunnelException.getMessage(), tunnelException);
            suspectSessions.put(fingerprint, new SuspectedSessionEnvelope(sentAt));

            try {
                refreshSession(fingerprint);
            } catch (Exception refreshSessionException) {
                tunnelException.addSuppressed(refreshSessionException);
                throw tunnelException;
            }
        }

        Instant retriedAt = Instant.now();
        try {
            InputStream stream = tunnelClient.stream(request);
            clearResolvedSuspect(fingerprint);
            return stream;
        } catch (TunnelClientProtocolException tunnelException) {
            if (ThrowableUtils.checkThrowable(tunnelException, InterruptedException.class)) {
                throw tunnelException;
            }

            suspectSessions.put(fingerprint, new SuspectedSessionEnvelope(retriedAt));
            throw tunnelException;
        }
    }

    private void refreshSession(String fingerprint) throws IOException {
        try {
            lockableOperationSessionRefresh.executeWithKeyLock(fingerprint, () -> {
                HandshakeTrustedOutStore.TrustedOut trustedOut = handshakeTrustedOutStore
                        .getRequired(fingerprint).getValue();
                if (isSessionHasToBeRefreshed(fingerprint, trustedOut)) {
                    log.info("Refreshing session for fingerprint {}", fingerprint);
                    URI address = apiHandshakeFacade.getAvailableHandshakeAddress(fingerprint);
                    if (getSessionLastUpdated(trustedOut).equals(getSessionLastUpdated(handshakeTrustedOutStore.getRequired(fingerprint).getValue()))) {
                        apiHandshakeFacade.systemHandshakeExtend(fingerprint, address);
                        log.info("Refreshing session for fingerprint has been completed {}", fingerprint);
                    } else {
                        log.debug("Session for fingerprint was already refreshed by another thread {}", fingerprint);
                    }
                } else {
                    log.debug("Session for fingerprint was already refreshed by another thread {}", fingerprint);
                }
                clearResolvedSuspect(fingerprint);
            });
        } catch (Exception e) {
            throw ThrowableUtils.rethrowIOException(e);
        }
    }

    private boolean isSessionHasToBeRefreshed(String fingerprint, HandshakeTrustedOutStore.TrustedOut trustedOut) {
        Instant sessionLastUpdated = getSessionLastUpdated(trustedOut);

        if (Instant.now().isAfter(sessionLastUpdated.plus(SESSION_TTL))) {
            return true;
        }

        boolean bothHaveSameSessionId = handshakeSessionOutStore
                .get(fingerprint)
                .stream()
                .anyMatch(it -> trustedOut.sessionId().equals(it.getValue().sessionId()));

        if (!bothHaveSameSessionId) {
            return true;
        }

        SuspectedSessionEnvelope suspectedSessionEnvelope = suspectSessions.get(fingerprint);

        if (suspectedSessionEnvelope == null) {
            return false;
        }

        if (sessionLastUpdated.isAfter(suspectedSessionEnvelope.failAt())) {
            return false;
        }

        return true;
    }

    private boolean isSessionHasToBeRefreshed(String fingerprint) {
        HandshakeTrustedOutStore.TrustedOut trustedOut = handshakeTrustedOutStore
                .getRequired(fingerprint).getValue();
        return isSessionHasToBeRefreshed(fingerprint, trustedOut);
    }

    private void clearResolvedSuspect(String fingerprint) {
        CommonUtils.executeSafety(() -> {
            SuspectedSessionEnvelope suspected = suspectSessions.get(fingerprint);

            if (suspected == null) {
                return;
            }

            HandshakeTrustedOutStore.TrustedOut trustedOut = handshakeTrustedOutStore.getRequired(fingerprint)
                    .getValue();
            Instant sessionUpdated = getSessionLastUpdated(trustedOut);

            if (sessionUpdated.isAfter(suspected.failAt())) {
                suspectSessions.remove(fingerprint, suspected);
            }
        });
    }

    private Instant getSessionLastUpdated(HandshakeTrustedOutStore.TrustedOut trustedOut) {
        return Stream.of(trustedOut.updated(), trustedOut.systemUpdated())
                .max(Instant::compareTo)
                .orElseThrow();
    }

    private record SuspectedSessionEnvelope(Instant failAt) {
    }
}
