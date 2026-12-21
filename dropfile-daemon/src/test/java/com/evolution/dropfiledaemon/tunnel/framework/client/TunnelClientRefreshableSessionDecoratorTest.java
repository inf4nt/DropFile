package com.evolution.dropfiledaemon.tunnel.framework.client;

import com.evolution.dropfile.store.framework.RuntimeKeyValueStore;
import com.evolution.dropfiledaemon.facade.ApiHandshakeFacade;
import com.evolution.dropfiledaemon.handshake.store.RuntimeHandshakeSessionOutStore;
import com.evolution.dropfiledaemon.handshake.store.api.HandshakeSessionOutStore;
import com.evolution.dropfiledaemon.handshake.store.api.HandshakeTrustedOutStore;
import com.evolution.dropfiledaemon.tunnel.framework.TunnelClient;
import com.evolution.dropfiledaemon.tunnel.framework.exception.TunnelClientProtocolException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TunnelClientRefreshableSessionDecoratorTest {

    private static final String FINGERPRINT = "fp-1";

    private static final URI ADDRESS = URI.create("http://127.0.0.1:18181");

    private final HandshakeTrustedOutStore trustedOutStore = new RuntimeTrustedOutStore();

    private final HandshakeSessionOutStore sessionOutStore = new RuntimeHandshakeSessionOutStore();

    private TunnelClient tunnelClient;

    private ApiHandshakeFacade apiHandshakeFacade;

    private TunnelClientRefreshableSessionDecorator underTest;

    @BeforeEach
    void before() throws Exception {
        tunnelClient = mock(TunnelClient.class);
        apiHandshakeFacade = mock(ApiHandshakeFacade.class);
        when(apiHandshakeFacade.getAvailableHandshakeAddress(FINGERPRINT)).thenReturn(ADDRESS);
        // A refresh switches the session, as the real handshake does: a new session id and a later update time.
        doAnswer(invocation -> {
            sleepToSeparateInstants();
            putSession(UUID.randomUUID(), Instant.now());
            return null;
        }).when(apiHandshakeFacade).systemHandshakeExtend(eq(FINGERPRINT), any());

        underTest = new TunnelClientRefreshableSessionDecorator(
                tunnelClient, apiHandshakeFacade, trustedOutStore, sessionOutStore
        );
    }

    @Test
    void stream_ShouldNotRefresh_WhenSessionIsFresh() throws Exception {
        putSession(UUID.randomUUID(), Instant.now());
        InputStream response = new ByteArrayInputStream(new byte[]{1});
        when(tunnelClient.stream(any())).thenReturn(response);

        InputStream result = underTest.stream(request());

        assertSame(response, result);
        verify(apiHandshakeFacade, never()).systemHandshakeExtend(any(), any());
        verify(tunnelClient, times(1)).stream(any());
    }

    @Test
    void stream_ShouldRefreshBeforeSending_WhenSessionTtlHasPassed() throws Exception {
        putSession(UUID.randomUUID(), Instant.now().minus(Duration.ofHours(2)));
        InputStream response = new ByteArrayInputStream(new byte[]{1});
        when(tunnelClient.stream(any())).thenReturn(response);

        InputStream result = underTest.stream(request());

        assertSame(response, result);
        verify(apiHandshakeFacade, times(1)).systemHandshakeExtend(eq(FINGERPRINT), any());
        verify(tunnelClient, times(1)).stream(any());
    }

    @Test
    void stream_ShouldRefreshBeforeSending_WhenSessionIdsDiffer() throws Exception {
        Instant now = Instant.now();
        trustedOutStore.save(FINGERPRINT, trustedOut(UUID.randomUUID(), now));
        sessionOutStore.save(FINGERPRINT, sessionOut(UUID.randomUUID()));
        when(tunnelClient.stream(any())).thenReturn(new ByteArrayInputStream(new byte[]{1}));

        underTest.stream(request());

        verify(apiHandshakeFacade, times(1)).systemHandshakeExtend(eq(FINGERPRINT), any());
    }

    @Test
    void stream_ShouldRefreshAndRetryOnce_WhenTheFirstAttemptFails() throws Exception {
        putSession(UUID.randomUUID(), Instant.now());
        InputStream response = new ByteArrayInputStream(new byte[]{1});
        when(tunnelClient.stream(any()))
                .thenThrow(new TunnelClientProtocolException("404"))
                .thenReturn(response);

        InputStream result = underTest.stream(request());

        assertSame(response, result);
        verify(apiHandshakeFacade, times(1)).systemHandshakeExtend(eq(FINGERPRINT), any());
        verify(tunnelClient, times(2)).stream(any());
    }

    @Test
    void stream_ShouldThrowAndKeepTheSessionSuspect_WhenTheRetryFailsToo() throws Exception {
        putSession(UUID.randomUUID(), Instant.now());
        when(tunnelClient.stream(any())).thenThrow(new TunnelClientProtocolException("404"));

        assertThrows(TunnelClientProtocolException.class, () -> underTest.stream(request()));
        verify(apiHandshakeFacade, times(1)).systemHandshakeExtend(eq(FINGERPRINT), any());

        // The session is still suspect, so the next request refreshes it before sending.
        InputStream response = new ByteArrayInputStream(new byte[]{1});
        doReturn(response).when(tunnelClient).stream(any());
        assertSame(response, underTest.stream(request()));
        verify(apiHandshakeFacade, times(2)).systemHandshakeExtend(eq(FINGERPRINT), any());
    }

    @Test
    void stream_ShouldNotRefresh_WhenTheFailureWasCausedByAnInterrupt() throws Exception {
        putSession(UUID.randomUUID(), Instant.now());
        TunnelClientProtocolException interrupted = new TunnelClientProtocolException(
                "interrupted", new InterruptedException()
        );
        when(tunnelClient.stream(any())).thenThrow(interrupted);

        TunnelClientProtocolException thrown = assertThrows(
                TunnelClientProtocolException.class, () -> underTest.stream(request())
        );

        assertSame(interrupted, thrown);
        verify(apiHandshakeFacade, never()).systemHandshakeExtend(any(), any());
        verify(tunnelClient, times(1)).stream(any());
    }

    @Test
    void stream_ShouldNotSend_WhenTheRefreshBeforeSendingFails() throws Exception {
        putSession(UUID.randomUUID(), Instant.now().minus(Duration.ofHours(2)));
        doThrow(new ExecutionException("handshake failed", new IOException("down")))
                .when(apiHandshakeFacade).systemHandshakeExtend(eq(FINGERPRINT), any());

        IOException thrown = assertThrows(IOException.class, () -> underTest.stream(request()));

        assertTrue(thrown.getMessage().contains("session refresh failure"));
        verify(tunnelClient, never()).stream(any());
    }

    @Test
    void stream_ShouldThrowTheTunnelFailureWithTheRefreshFailureSuppressed_WhenTheRefreshAfterAFailureFails()
            throws Exception {
        putSession(UUID.randomUUID(), Instant.now());
        TunnelClientProtocolException failure = new TunnelClientProtocolException("404");
        when(tunnelClient.stream(any())).thenThrow(failure);
        doThrow(new ExecutionException("handshake failed", new IOException("down")))
                .when(apiHandshakeFacade).systemHandshakeExtend(eq(FINGERPRINT), any());

        TunnelClientProtocolException thrown = assertThrows(
                TunnelClientProtocolException.class, () -> underTest.stream(request())
        );

        assertSame(failure, thrown);
        assertEquals(1, thrown.getSuppressed().length);
        verify(tunnelClient, times(1)).stream(any());
    }

    @Test
    void stream_ShouldFail_WhenTheConnectionIsUnknown() throws Exception {
        IOException thrown = assertThrows(IOException.class, () -> underTest.stream(request()));

        assertInstanceOf(Exception.class, thrown.getCause());
        verify(tunnelClient, never()).stream(any());
    }

    @Test
    void stream_ShouldRefreshOnce_WhenManyThreadsSeeAnExpiredSession() throws Exception {
        putSession(UUID.randomUUID(), Instant.now().minus(Duration.ofHours(2)));
        when(tunnelClient.stream(any())).thenAnswer(_ -> new ByteArrayInputStream(new byte[]{1}));
        int threads = 10;

        try (ExecutorService executor = Executors.newFixedThreadPool(threads)) {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<InputStream>> results = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                results.add(executor.submit(() -> {
                    start.await();
                    return underTest.stream(request());
                }));
            }
            start.countDown();
            for (Future<InputStream> result : results) {
                assertArrayEquals(new byte[]{1}, result.get(10, TimeUnit.SECONDS).readAllBytes());
            }
        }

        verify(apiHandshakeFacade, times(1)).systemHandshakeExtend(eq(FINGERPRINT), any());
        verify(tunnelClient, times(threads)).stream(any());
    }

    /**
     * A request sent with the old keys fails after another thread has switched the session. The failure belongs to the
     * old session, so it must not make the new one look broken and must not start one more refresh (audit 1.2).
     */
    @Test
    void stream_ShouldNotRefreshAgain_WhenARequestInFlightFailsAfterTheSessionWasSwitched() throws Exception {
        putSession(UUID.randomUUID(), Instant.now());
        CountDownLatch sent = new CountDownLatch(1);
        CountDownLatch switched = new CountDownLatch(1);
        AtomicInteger calls = new AtomicInteger();
        InputStream response = new ByteArrayInputStream(new byte[]{1});
        when(tunnelClient.stream(any())).thenAnswer(_ -> {
            if (calls.incrementAndGet() == 1) {
                sent.countDown();
                switched.await(10, TimeUnit.SECONDS);
                throw new TunnelClientProtocolException("404: the session was replaced");
            }
            return response;
        });

        try (ExecutorService executor = Executors.newSingleThreadExecutor()) {
            Future<InputStream> inFlight = executor.submit(() -> underTest.stream(request()));

            assertTrue(sent.await(10, TimeUnit.SECONDS));
            // Another thread refreshes the session while the request above is on the wire.
            sleepToSeparateInstants();
            putSession(UUID.randomUUID(), Instant.now());
            sleepToSeparateInstants();
            switched.countDown();

            assertSame(response, inFlight.get(10, TimeUnit.SECONDS));
        }

        verify(apiHandshakeFacade, never()).systemHandshakeExtend(any(), any());
        verify(tunnelClient, times(2)).stream(any());
    }

    /**
     * The same race as above, on the retry after a refresh: the retry is on the wire while another thread switches the
     * session again, and then it fails. That failure belongs to the session that was replaced, so the next request must
     * not refresh a session that is already new.
     */
    @Test
    void stream_ShouldNotRefreshAgain_WhenTheRetryInFlightFailsAfterTheSessionWasSwitched() throws Exception {
        putSession(UUID.randomUUID(), Instant.now());
        CountDownLatch retrySent = new CountDownLatch(1);
        CountDownLatch switched = new CountDownLatch(1);
        AtomicInteger calls = new AtomicInteger();
        InputStream response = new ByteArrayInputStream(new byte[]{1});
        when(tunnelClient.stream(any())).thenAnswer(_ -> {
            int call = calls.incrementAndGet();
            if (call == 1) {
                throw new TunnelClientProtocolException("404: the first attempt");
            }
            if (call == 2) {
                retrySent.countDown();
                switched.await(10, TimeUnit.SECONDS);
                throw new TunnelClientProtocolException("404: the session was replaced during the retry");
            }
            return response;
        });

        try (ExecutorService executor = Executors.newSingleThreadExecutor()) {
            Future<InputStream> failing = executor.submit(() -> underTest.stream(request()));

            assertTrue(retrySent.await(10, TimeUnit.SECONDS));
            // The first failure has already caused one refresh. Another thread switches the session again.
            sleepToSeparateInstants();
            putSession(UUID.randomUUID(), Instant.now());
            sleepToSeparateInstants();
            switched.countDown();

            assertThrows(ExecutionException.class, () -> failing.get(10, TimeUnit.SECONDS));
        }
        verify(apiHandshakeFacade, times(1)).systemHandshakeExtend(eq(FINGERPRINT), any());

        assertSame(response, underTest.stream(request()));

        verify(apiHandshakeFacade, times(1)).systemHandshakeExtend(eq(FINGERPRINT), any());
    }

    /**
     * The age of a session is the later of the user update and the system update, so a session that was extended by
     * either one is fresh.
     */
    @Test
    void stream_ShouldUseTheLaterOfUpdatedAndSystemUpdated() throws Exception {
        Instant now = Instant.now();
        Instant old = now.minus(Duration.ofHours(2));
        when(tunnelClient.stream(any())).thenAnswer(_ -> new ByteArrayInputStream(new byte[]{1}));

        UUID userExtended = UUID.randomUUID();
        trustedOutStore.save(FINGERPRINT, trustedOut(userExtended, now, old));
        sessionOutStore.save(FINGERPRINT, sessionOut(userExtended));
        underTest.stream(request());

        UUID systemExtended = UUID.randomUUID();
        trustedOutStore.save(FINGERPRINT, trustedOut(systemExtended, old, now));
        sessionOutStore.save(FINGERPRINT, sessionOut(systemExtended));
        underTest.stream(request());

        verify(apiHandshakeFacade, never()).systemHandshakeExtend(any(), any());
    }

    @Test
    void stream_ShouldNotMarkTheSessionSuspect_WhenTheRetryFailureWasCausedByAnInterrupt() throws Exception {
        putSession(UUID.randomUUID(), Instant.now());
        TunnelClientProtocolException interrupted = new TunnelClientProtocolException(
                "interrupted", new InterruptedException()
        );
        InputStream response = new ByteArrayInputStream(new byte[]{1});
        when(tunnelClient.stream(any()))
                .thenThrow(new TunnelClientProtocolException("404"))
                .thenThrow(interrupted)
                .thenReturn(response);

        TunnelClientProtocolException thrown = assertThrows(
                TunnelClientProtocolException.class, () -> underTest.stream(request())
        );
        assertSame(interrupted, thrown);
        verify(apiHandshakeFacade, times(1)).systemHandshakeExtend(eq(FINGERPRINT), any());

        // An interrupt says nothing about the session, so the next request does not refresh it again.
        assertSame(response, underTest.stream(request()));
        verify(apiHandshakeFacade, times(1)).systemHandshakeExtend(eq(FINGERPRINT), any());
    }

    @Test
    void purge_ShouldForgetTheSuspectSessionOfAConnectionThatIsGone() throws Exception {
        Instant now = Instant.now();
        putSession(UUID.randomUUID(), now);
        when(tunnelClient.stream(any()))
                .thenThrow(new TunnelClientProtocolException("404"))
                .thenThrow(new TunnelClientProtocolException("404"))
                .thenAnswer(_ -> new ByteArrayInputStream(new byte[]{1}));
        assertThrows(TunnelClientProtocolException.class, () -> underTest.stream(request()));
        verify(apiHandshakeFacade, times(1)).systemHandshakeExtend(eq(FINGERPRINT), any());

        // The connection is removed and then paired again. Its session is older than the failure that was recorded,
        // so a suspect entry that survived the purge would make the new connection refresh at once.
        trustedOutStore.remove(FINGERPRINT);
        sessionOutStore.remove(FINGERPRINT);
        underTest.purge();
        putSession(UUID.randomUUID(), now.minus(Duration.ofMinutes(1)));

        underTest.stream(request());

        verify(apiHandshakeFacade, times(1)).systemHandshakeExtend(eq(FINGERPRINT), any());
    }

    /**
     * The session is refreshed before the request is sent, and then the request fails. The failure belongs to the new
     * session, so it is dated after that refresh and the session is refreshed again.
     */
    @Test
    void stream_ShouldRefreshAgainAfterAFailure_WhenTheSessionWasRefreshedBeforeSending() throws Exception {
        putSession(UUID.randomUUID(), Instant.now().minus(Duration.ofHours(2)));
        InputStream response = new ByteArrayInputStream(new byte[]{1});
        when(tunnelClient.stream(any()))
                .thenThrow(new TunnelClientProtocolException("404"))
                .thenReturn(response);

        assertSame(response, underTest.stream(request()));

        verify(apiHandshakeFacade, times(2)).systemHandshakeExtend(eq(FINGERPRINT), any());
        verify(tunnelClient, times(2)).stream(any());
    }

    /**
     * A request that succeeds while the session is suspect, and before any refresh, says nothing about the failure
     * that made it suspect: the next request still has to refresh the session.
     */
    @Test
    void stream_ShouldKeepTheSuspect_WhenARequestInFlightSucceedsBeforeTheSessionWasRefreshed() throws Exception {
        putSession(UUID.randomUUID(), Instant.now());
        AtomicBoolean refreshFails = new AtomicBoolean(true);
        doAnswer(invocation -> {
            if (refreshFails.get()) {
                throw new ExecutionException("handshake failed", new IOException("down"));
            }
            sleepToSeparateInstants();
            putSession(UUID.randomUUID(), Instant.now());
            return null;
        }).when(apiHandshakeFacade).systemHandshakeExtend(eq(FINGERPRINT), any());

        CountDownLatch sent = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger calls = new AtomicInteger();
        InputStream response = new ByteArrayInputStream(new byte[]{1});
        when(tunnelClient.stream(any())).thenAnswer(_ -> {
            int call = calls.incrementAndGet();
            if (call == 1) {
                sent.countDown();
                release.await(10, TimeUnit.SECONDS);
                return response;
            }
            if (call == 2) {
                throw new TunnelClientProtocolException("404");
            }
            return response;
        });

        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Future<InputStream> succeeding = executor.submit(() -> underTest.stream(request()));
            assertTrue(sent.await(10, TimeUnit.SECONDS));

            // The second request fails and its refresh fails too, so the session stays suspect and is not replaced.
            Future<InputStream> failing = executor.submit(() -> underTest.stream(request()));
            assertThrows(ExecutionException.class, () -> failing.get(10, TimeUnit.SECONDS));
            verify(apiHandshakeFacade, times(1)).systemHandshakeExtend(eq(FINGERPRINT), any());

            release.countDown();
            assertSame(response, succeeding.get(10, TimeUnit.SECONDS));
        }

        refreshFails.set(false);
        assertSame(response, underTest.stream(request()));

        verify(apiHandshakeFacade, times(2)).systemHandshakeExtend(eq(FINGERPRINT), any());
    }

    @Test
    void stream_ShouldNotExtend_WhenTheSessionChangesWhileTheAddressIsResolved() throws Exception {
        putSession(UUID.randomUUID(), Instant.now().minus(Duration.ofHours(2)));
        // Another thread finishes its refresh while this one is still looking for an address.
        doAnswer(invocation -> {
            sleepToSeparateInstants();
            putSession(UUID.randomUUID(), Instant.now());
            return ADDRESS;
        }).when(apiHandshakeFacade).getAvailableHandshakeAddress(FINGERPRINT);
        InputStream response = new ByteArrayInputStream(new byte[]{1});
        when(tunnelClient.stream(any())).thenReturn(response);

        assertSame(response, underTest.stream(request()));

        verify(apiHandshakeFacade, never()).systemHandshakeExtend(any(), any());
    }

    @Test
    void stream_ShouldRefreshOnlyAfterTheSessionTtl() throws Exception {
        when(tunnelClient.stream(any())).thenAnswer(_ -> new ByteArrayInputStream(new byte[]{1}));

        putSession(UUID.randomUUID(), Instant.now().minus(Duration.ofMinutes(59)));
        underTest.stream(request());
        verify(apiHandshakeFacade, never()).systemHandshakeExtend(any(), any());

        putSession(UUID.randomUUID(), Instant.now().minus(Duration.ofMinutes(61)));
        underTest.stream(request());
        verify(apiHandshakeFacade, times(1)).systemHandshakeExtend(eq(FINGERPRINT), any());
    }

    @Test
    void stream_ShouldRefresh_WhenThereIsNoSessionForTheConnection() throws Exception {
        trustedOutStore.save(FINGERPRINT, trustedOut(UUID.randomUUID(), Instant.now()));
        when(tunnelClient.stream(any())).thenAnswer(_ -> new ByteArrayInputStream(new byte[]{1}));

        underTest.stream(request());

        verify(apiHandshakeFacade, times(1)).systemHandshakeExtend(eq(FINGERPRINT), any());
    }

    private TunnelClient.Request request() {
        return TunnelClient.Request.builder("command", FINGERPRINT).build();
    }

    private void putSession(UUID sessionId, Instant updated) {
        trustedOutStore.save(FINGERPRINT, trustedOut(sessionId, updated));
        sessionOutStore.save(FINGERPRINT, sessionOut(sessionId));
    }

    private HandshakeTrustedOutStore.TrustedOut trustedOut(UUID sessionId, Instant updated) {
        return trustedOut(sessionId, updated, updated);
    }

    private HandshakeTrustedOutStore.TrustedOut trustedOut(UUID sessionId, Instant updated, Instant systemUpdated) {
        return new HandshakeTrustedOutStore.TrustedOut(
                new HandshakeTrustedOutStore.HandshakeKeys(new byte[]{1}, new byte[]{2}, new byte[]{3}),
                new HandshakeTrustedOutStore.NodeKeys(new byte[]{4}),
                List.of(new HandshakeTrustedOutStore.AddressEnvelope(ADDRESS, updated)),
                sessionId,
                updated,
                systemUpdated,
                updated
        );
    }

    private HandshakeSessionOutStore.SessionOut sessionOut(UUID sessionId) {
        return new HandshakeSessionOutStore.SessionOut(new byte[]{5}, new byte[]{6}, sessionId);
    }

    /**
     * The decorator compares instants, so the test keeps them apart instead of relying on the clock resolution.
     */
    private void sleepToSeparateInstants() throws InterruptedException {
        Thread.sleep(5);
    }

    private static final class RuntimeTrustedOutStore
            extends RuntimeKeyValueStore<HandshakeTrustedOutStore.TrustedOut>
            implements HandshakeTrustedOutStore {
    }
}
