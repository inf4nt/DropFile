package com.evolution.dropfiletui.screen;

import com.evolution.dropfile.common.dto.HandshakeApiTrustOutResponseDTO;
import com.evolution.dropfiletui.app.TestUi;
import com.evolution.dropfiletui.daemon.DaemonApi;
import com.evolution.dropfiletui.daemon.DaemonException;
import com.evolution.dropfiletui.daemon.TrustedPeer;
import dev.tamboui.tui.event.KeyCode;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;

class ConnectScreensTest {

    private final List<TrustedPeer> peers = new CopyOnWriteArrayList<>();

    private final List<String> calls = new CopyOnWriteArrayList<>();

    private volatile DaemonException failure;

    private final DaemonApi daemon = new DaemonApi(null, null) {
        @Override
        public List<TrustedPeer> trustedOut() {
            return new ArrayList<>(peers);
        }

        private void record(String call) throws DaemonException {
            calls.add(call);
            if (failure != null) {
                throw failure;
            }
        }

        @Override
        public void connect(String address, String accessKey) throws DaemonException {
            record("connect " + address + " [" + accessKey + "]");
        }

        @Override
        public void connectKnown(String address, String fingerprint) throws DaemonException {
            record("known " + address + " " + fingerprint);
        }

        @Override
        public void connectCurrent(String address) throws DaemonException {
            record("current " + address);
        }

        @Override
        public void ping(String fingerprint) throws DaemonException {
            record("ping " + fingerprint);
        }

        @Override
        public void disconnect(String fingerprint) throws DaemonException {
            record("disconnect " + fingerprint);
        }
    };

    private TrustedPeer peer(String fingerprint, boolean current) {
        Instant time = Instant.parse("2027-01-01T10:00:00Z");
        return new TrustedPeer(fingerprint, current, List.of(new HandshakeApiTrustOutResponseDTO(fingerprint,
                "node" + fingerprint, "own", UUID.randomUUID(), URI.create("http://" + fingerprint + ".test:1"),
                time, time, time, current ? time.plusSeconds(1) : time)));
    }

    private Failures failures(com.evolution.dropfiletui.app.UiContext context) {
        return new Failures(context, () -> {
            throw new IllegalStateException("start screen");
        });
    }

    private TestUi trustedOut() {
        peers.add(peer("aaaa", true));
        peers.add(peer("bbbb", false));
        TestUi ui = new TestUi(40, 12, context -> new TrustedOutScreen(context, daemon, failures(context)));
        ui.awaitText("bbbb.test");
        return ui;
    }

    @Test
    void theAccessKeyGoesWithoutTheSpacesAroundIt() {
        try (TestUi ui = trustedOut()) {
            ui.ctrl('n');
            ui.type("http://c.test:1");
            ui.key(KeyCode.TAB);
            ui.key(KeyCode.TAB);
            ui.type(" fake-fake-fake ");
            assertThat(ui.screen()).doesNotContain("fake-fake");
            ui.key(KeyCode.ENTER);

            ui.awaitText("Connected: http://c.test:1");
            assertThat(calls).containsExactly("connect http://c.test:1 [fake-fake-fake]");
        }
    }

    @Test
    void theOtherChoicesNeedNoKey() {
        try (TestUi ui = trustedOut()) {
            ui.ctrl('n');
            ui.type("http://c.test:1");
            ui.key(KeyCode.TAB);
            ui.key(KeyCode.RIGHT);
            assertThat(ui.screen()).contains("peer aaaa").doesNotContain("Access key");
            ui.key(KeyCode.ENTER);
            ui.awaitText("Connected: http://c.test:1");

            ui.ctrl('n');
            ui.type("http://d.test:1");
            ui.key(KeyCode.TAB);
            ui.key(KeyCode.LEFT);
            ui.key(KeyCode.ENTER);
            ui.await(() -> calls.size() == 2);

            assertThat(calls).containsExactly("known http://c.test:1 aaaa", "current http://d.test:1");
        }
    }

    @Test
    void aFailedConnectionKeepsTheFormWithItsValues() {
        try (TestUi ui = trustedOut()) {
            failure = new DaemonException(DaemonException.Kind.REFUSED, "Target address is unreachable", null);
            ui.ctrl('n');
            ui.type("http://c.test:1");
            ui.key(KeyCode.TAB);
            ui.key(KeyCode.TAB);
            ui.type("fake-fake-fake");
            ui.key(KeyCode.ENTER);
            ui.awaitText("unreachable");
            ui.key(KeyCode.ESCAPE);

            assertThat(ui.screen()).contains("connections connect", "http://c.test:1", "**************");
        }
    }

    @Test
    void pingActsOnTheRowUnderTheCursorAndDisconnectOnTheChosenPeers() {
        try (TestUi ui = trustedOut()) {
            ui.key(KeyCode.DOWN);
            ui.ctrl('y');
            ui.awaitText("answers");
            ui.ctrl('d');
            ui.key(KeyCode.TAB);
            ui.key(KeyCode.ENTER);
            ui.await(() -> calls.size() == 2);

            assertThat(calls).containsExactly("ping bbbb", "disconnect bbbb");
        }
    }

    @Test
    void currentDisconnectsThePeerThatWasShownWhenTheQuestionOpened() {
        peers.add(peer("aaaa", true));
        try (TestUi ui = new TestUi(40, 20, context -> new CurrentScreen(context, daemon, failures(context)))) {
            ui.awaitText("aaaa.test");
            ui.ctrl('d');
            peers.set(0, peer("bbbb", true));
            ui.tick();
            ui.clock.forward(java.time.Duration.ofSeconds(3));
            ui.tick();
            ui.key(KeyCode.TAB);
            ui.key(KeyCode.ENTER);

            ui.await(() -> !calls.isEmpty());
            assertThat(calls).containsExactly("disconnect aaaa");
        }
    }

    @Test
    void withoutAPeerCurrentOffersOnlyToConnect() {
        try (TestUi ui = new TestUi(40, 12, context -> new CurrentScreen(context, daemon, failures(context)))) {
            ui.awaitText("Not connected");
            ui.ctrl('d');
            ui.ctrl('y');

            assertThat(ui.screen()).contains("Not connected", "^N connect");
            assertThat(calls).isEmpty();
        }
    }
}
