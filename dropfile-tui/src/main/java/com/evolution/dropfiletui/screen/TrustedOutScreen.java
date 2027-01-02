package com.evolution.dropfiletui.screen;

import com.evolution.dropfiletui.app.UiContext;
import com.evolution.dropfiletui.component.Action;
import com.evolution.dropfiletui.component.Column;
import com.evolution.dropfiletui.component.DataTable;
import com.evolution.dropfiletui.component.Shortcut;
import com.evolution.dropfiletui.daemon.DaemonApi;
import com.evolution.dropfiletui.daemon.TrustedPeer;
import com.evolution.dropfiletui.text.Times;

import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

/** The peers this machine connected to. */
public class TrustedOutScreen extends TableScreen<TrustedPeer> {

    private final DaemonApi daemon;

    private final Failures failures;

    public TrustedOutScreen(UiContext ui, DaemonApi daemon, Failures failures) {
        super("connections trusted-out", ui, failures, Duration.ofSeconds(2), daemon::trustedOut, createTable(ui),
                new PeerViews()::name);
        this.daemon = daemon;
        this.failures = failures;
    }

    // static: it runs before the constructor of the superclass
    private static DataTable<TrustedPeer> createTable(UiContext ui) {
        PeerViews views = new PeerViews();
        Column<TrustedPeer> address = new Column<>("Address", 0, 22, 60, Column.Fit.MIDDLE, views::name,
                Comparator.comparing(TrustedPeer::address));
        Column<TrustedPeer> peer = new Column<>("Peer", 1, 12, 12, Column.Fit.END, TrustedPeer::fingerprint,
                Comparator.comparing(TrustedPeer::fingerprint));
        Column<TrustedPeer> current = new Column<>("Current", 2, 7, 7, Column.Fit.END,
                row -> row.current() ? "yes" : "", Comparator.comparing(TrustedPeer::current));
        Column<TrustedPeer> session = new Column<>("Session", 3, 7, 7, Column.Fit.END,
                row -> row.latest().sessionId() == null ? "" : "open",
                Comparator.comparing(row -> row.latest().sessionId() != null));
        Column<TrustedPeer> lastSeen = new Column<>("Last seen", 4, 16, 16, Column.Fit.END,
                row -> Times.minutes(row.latest().lastSeen()),
                Comparator.comparing(row -> row.latest().lastSeen()));
        Comparator<TrustedPeer> latestFirst = Comparator.<TrustedPeer, java.time.Instant>comparing(
                row -> row.latest().updated()).reversed();
        return new DataTable<>(ui.screens().focus(), List.of(address, peer, current, session, lastSeen),
                TrustedPeer::fingerprint,
                row -> row.fingerprint() + "\n" + row.addresses().stream()
                        .map(it -> it.address().toString()).collect(Collectors.joining("\n")),
                latestFirst, Comparator.comparingInt(row -> 0),
                "Not connected to any peer. Press Ctrl+N to connect.", true);
    }

    @Override
    protected List<Action> sectionActions() {
        Optional<TrustedPeer> peer = table().current();
        boolean ready = peer.isPresent() && !busy();
        return List.of(
                new Action(Shortcut.OPEN, "details", peer.isPresent(), () -> peer.ifPresent(this::details)),
                new Action(Shortcut.NEW, "connect", true, () -> connect(peer)),
                new Action(Shortcut.PING, "ping", ready, () -> peer.ifPresent(value -> execute(
                        "ping " + value.address(), "ping: " + value.address() + " answers",
                        () -> daemon.ping(value.fingerprint())))),
                new Action(Shortcut.RECONNECT, "reconnect", ready, () -> peer.ifPresent(value -> execute(
                        "reconnect " + value.address(), "reconnect: " + value.address() + " connected",
                        () -> daemon.reconnect(value.fingerprint())))),
                new Action(Shortcut.REMOVE, "disconnect", ready, () -> confirmEach("disconnect",
                        "Disconnect from these peers? To connect to them again you need a new access key.",
                        "disconnected", daemon::disconnect)),
                new Action(Shortcut.REMOVE_ALL, "disconnect all", !table().rows().isEmpty() && !busy(),
                        () -> confirmAll("disconnect all",
                                "Disconnect from all peers? To connect to them again you need new access keys.",
                                "Disconnected from all peers", daemon::disconnectAll)));
    }

    private void connect(Optional<TrustedPeer> peer) {
        new ConnectForm(ui(), daemon, failures, "", peer, !table().rows().isEmpty(), this::refreshNow).open();
    }

    private void details(TrustedPeer peer) {
        PeerViews views = new PeerViews();
        ui().screens().push(new DetailsScreen<>(ui(), "connections trusted-out: details", this, peer.fingerprint(),
                peer, views::parts, List::of));
    }
}
