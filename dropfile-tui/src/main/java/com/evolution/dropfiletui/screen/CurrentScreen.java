package com.evolution.dropfiletui.screen;

import com.evolution.dropfiletui.app.UiContext;
import com.evolution.dropfiletui.component.Action;
import com.evolution.dropfiletui.component.ConfirmDialog;
import com.evolution.dropfiletui.component.DetailsView;
import com.evolution.dropfiletui.component.Shortcut;
import com.evolution.dropfiletui.daemon.DaemonApi;
import com.evolution.dropfiletui.daemon.TrustedPeer;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

/** The peer in use: browse and download go to it. */
public class CurrentScreen extends InfoScreen<List<TrustedPeer>> {

    private final DaemonApi daemon;

    private final Failures failures;

    // it reads the whole list: the endpoint for the latest peer answers 400 when there is none
    public CurrentScreen(UiContext ui, DaemonApi daemon, Failures failures) {
        super("connections current", ui, failures, Duration.ofSeconds(2), daemon::trustedOut);
        this.daemon = daemon;
        this.failures = failures;
    }

    @Override
    protected List<DetailsView.Part> parts(List<TrustedPeer> peers) {
        return peers.isEmpty() ? List.of() : new PeerViews().parts(peers.getFirst());
    }

    @Override
    protected String hint() {
        return "Not connected to any peer. Press Ctrl+N to connect.";
    }

    @Override
    public List<Action> actions() {
        Optional<TrustedPeer> peer = data() == null ? Optional.empty() : data().stream().findFirst();
        boolean ready = peer.isPresent() && !busy();
        return List.of(
                new Action(Shortcut.PING, "ping", ready, () -> peer.ifPresent(value -> execute(
                        "ping " + value.address(), "ping: " + value.address() + " answers",
                        () -> daemon.ping(value.fingerprint())))),
                new Action(Shortcut.RECONNECT, "reconnect", ready, () -> peer.ifPresent(value -> execute(
                        "reconnect " + value.address(), "reconnect: " + value.address() + " connected",
                        () -> daemon.reconnect(value.fingerprint())))),
                new Action(Shortcut.NEW, "connect", true, () -> new ConnectForm(ui(), daemon, failures, "",
                        Optional.empty(), peer.isPresent(), this::refreshNow).open()),
                new Action(Shortcut.REMOVE, "disconnect", ready, () -> peer.ifPresent(this::askDisconnect)),
                new Action(Shortcut.REFRESH, "refresh", true, this::refreshNow));
    }

    // the peer is the one that was shown when the question opened
    private void askDisconnect(TrustedPeer peer) {
        ui().screens().push(new ConfirmDialog(ui().screens(), "disconnect",
                "Disconnect from this peer? To connect to it again you need a new access key.",
                List.of(peer.address()), 0,
                () -> execute("disconnect " + peer.address(), "disconnect: " + peer.address() + " disconnected",
                        () -> daemon.disconnect(peer.fingerprint()))));
    }
}
