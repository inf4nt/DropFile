package com.evolution.dropfiletui.screen;

import com.evolution.dropfile.common.dto.ApiConnectionsDiscoveryLsResponseDTO;
import com.evolution.dropfile.common.dto.HandshakeApiTrustInResponseDTO;
import com.evolution.dropfile.common.dto.HandshakeApiTrustOutResponseDTO;
import com.evolution.dropfile.common.dto.TunnelTrafficResponseDTO;
import com.evolution.dropfiletui.app.TestUi;
import com.evolution.dropfiletui.app.UiContext;
import com.evolution.dropfiletui.daemon.DaemonApi;
import com.evolution.dropfiletui.daemon.TrustedPeer;
import dev.tamboui.tui.event.KeyCode;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;

class PeerSectionsTest {

    private static final Instant TIME = Instant.parse("2027-01-01T10:00:00Z");

    private final List<String> calls = new CopyOnWriteArrayList<>();

    private final List<ApiConnectionsDiscoveryLsResponseDTO> discovered = new CopyOnWriteArrayList<>();

    private final List<TrustedPeer> peers = new CopyOnWriteArrayList<>();

    private final DaemonApi daemon = new DaemonApi(null, null) {
        @Override
        public List<HandshakeApiTrustInResponseDTO> trustedIn() {
            return List.of(new HandshakeApiTrustInResponseDTO("aaaaaaaaaaaaaaaa", "own", null, TIME, TIME),
                    new HandshakeApiTrustInResponseDTO("bbbbbbbbbbbbbbbb", "own", null, TIME, TIME));
        }

        @Override
        public void revoke(String fingerprint) {
            calls.add("revoke " + fingerprint);
        }

        @Override
        public List<TunnelTrafficResponseDTO> traffic() {
            return new ArrayList<>(List.of(new TunnelTrafficResponseDTO("cccc", "1.00MB", "0B", "2.00MB", "0B")));
        }

        @Override
        public List<ApiConnectionsDiscoveryLsResponseDTO> discovered() {
            return new ArrayList<>(discovered);
        }

        @Override
        public List<TrustedPeer> trustedOut() {
            return new ArrayList<>(peers);
        }

        @Override
        public void connectKnown(String address, String fingerprint) {
            calls.add("known " + address + " " + fingerprint);
        }

        @Override
        public void connect(String address, String accessKey) {
            calls.add("new " + address);
        }
    };

    private Failures failures(UiContext context) {
        return new Failures(context, () -> {
            throw new IllegalStateException("start screen");
        });
    }

    @Test
    void revokeSendsOneRequestPerPeer() {
        try (TestUi ui = new TestUi(40, 12, context -> new TrustedInScreen(context, daemon, failures(context)))) {
            ui.awaitText("bbbb");
            ui.ctrl('t');
            ui.ctrl('d');
            ui.key(KeyCode.TAB);
            ui.key(KeyCode.ENTER);

            ui.awaitText("2 done");
            assertThat(calls).containsExactlyInAnyOrder("revoke aaaaaaaaaaaaaaaa", "revoke bbbbbbbbbbbbbbbb");
        }
    }

    @Test
    void trafficShowsSpeedAndDetails() {
        try (TestUi ui = new TestUi(80, 12, context -> new TrafficScreen(context, daemon, failures(context)))) {
            ui.awaitText("1.00MB/s");
            ui.key(KeyCode.ENTER);
            assertThat(ui.screen()).contains("Total down", "2.00MB");
        }
    }

    @Test
    void connectAsksForTheAddressAndChoosesTheKnownPeer() {
        discovered.add(new ApiConnectionsDiscoveryLsResponseDTO("node1",
                Set.of(URI.create("http://b.test:1"), URI.create("http://a.test:1")), TIME));
        peers.add(new TrustedPeer("ffff", true, List.of(new HandshakeApiTrustOutResponseDTO("ffff", "node1", "own",
                null, URI.create("http://old.test:1"), TIME, TIME, TIME, TIME))));
        try (TestUi ui = new TestUi(40, 12, context -> new DiscoveryScreen(context, daemon, failures(context)))) {
            ui.awaitText("a.test:1 +1");
            ui.ctrl('n');
            ui.key(KeyCode.DOWN);
            ui.key(KeyCode.ENTER);
            ui.awaitText("peer ffff");
            ui.key(KeyCode.ENTER);

            ui.await(() -> !calls.isEmpty());
            assertThat(calls).containsExactly("known http://b.test:1 ffff");
        }
    }

    @Test
    void anUnknownNodeNeedsAnAccessKey() {
        discovered.add(new ApiConnectionsDiscoveryLsResponseDTO("node2", Set.of(URI.create("http://a.test:1")), TIME));
        try (TestUi ui = new TestUi(40, 12, context -> new DiscoveryScreen(context, daemon, failures(context)))) {
            ui.awaitText("a.test:1");
            ui.ctrl('n');
            ui.awaitText("Access key");
            assertThat(ui.screen()).contains("< access key >", "http://a.test:1");
        }
    }
}
