package com.evolution.dropfiletui.screen;

import com.evolution.dropfile.common.dto.HandshakeApiTrustInResponseDTO;
import com.evolution.dropfiletui.app.UiContext;
import com.evolution.dropfiletui.component.Action;
import com.evolution.dropfiletui.component.Column;
import com.evolution.dropfiletui.component.DataTable;
import com.evolution.dropfiletui.component.DetailsView;
import com.evolution.dropfiletui.component.Shortcut;
import com.evolution.dropfiletui.daemon.DaemonApi;
import com.evolution.dropfiletui.text.Times;

import java.time.Duration;
import java.util.Comparator;
import java.util.List;

/** The peers that connected to this machine. */
public class TrustedInScreen extends TableScreen<HandshakeApiTrustInResponseDTO> {

    private final DaemonApi daemon;

    public TrustedInScreen(UiContext ui, DaemonApi daemon, Failures failures) {
        super("connections trusted-in", ui, failures, Duration.ofSeconds(2), daemon::trustedIn, createTable(ui),
                row -> row.remoteFp().substring(0, Math.min(12, row.remoteFp().length())));
        this.daemon = daemon;
    }

    // static: it runs before the constructor of the superclass
    private static DataTable<HandshakeApiTrustInResponseDTO> createTable(UiContext ui) {
        Column<HandshakeApiTrustInResponseDTO> peer = new Column<>("Peer", 0, 20, 64, Column.Fit.END,
                HandshakeApiTrustInResponseDTO::remoteFp,
                Comparator.comparing(HandshakeApiTrustInResponseDTO::remoteFp));
        Column<HandshakeApiTrustInResponseDTO> session = new Column<>("Session", 1, 7, 7, Column.Fit.END,
                row -> row.sessionId() == null ? "" : "open",
                Comparator.comparing(row -> row.sessionId() != null));
        Column<HandshakeApiTrustInResponseDTO> updated = new Column<>("Updated", 2, 16, 16, Column.Fit.END,
                row -> Times.minutes(row.updated()),
                Comparator.comparing(HandshakeApiTrustInResponseDTO::updated));
        Column<HandshakeApiTrustInResponseDTO> created = new Column<>("Created", 3, 16, 16, Column.Fit.END,
                row -> Times.minutes(row.created()),
                Comparator.comparing(HandshakeApiTrustInResponseDTO::created));
        return new DataTable<>(ui.screens().focus(), List.of(peer, session, updated, created),
                HandshakeApiTrustInResponseDTO::remoteFp, HandshakeApiTrustInResponseDTO::remoteFp,
                updated.order().reversed(), Comparator.comparingInt(row -> 0),
                "No peer has connected to this machine. Keys for that are in connections access.", true);
    }

    @Override
    protected List<Action> sectionActions() {
        boolean current = table().current().isPresent();
        return List.of(
                new Action(Shortcut.OPEN, "details", current, () -> table().current().ifPresent(this::details)),
                new Action(Shortcut.REMOVE, "revoke", current && !busy(), () -> confirmEach("revoke",
                        "Revoke the access of these peers? To connect again they need a new access key.",
                        "revoked", daemon::revoke)),
                new Action(Shortcut.REMOVE_ALL, "revoke all", !table().rows().isEmpty() && !busy(),
                        () -> confirmAll("revoke all",
                                "Revoke the access of all peers? To connect again they need new access keys.",
                                "The access of all peers is revoked", daemon::revokeAll)));
    }

    private void details(HandshakeApiTrustInResponseDTO row) {
        ui().screens().push(new DetailsScreen<>(ui(), "connections trusted-in: details", this, row.remoteFp(), row,
                shown -> List.of(
                        new DetailsView.Value("Fingerprint", shown.remoteFp()),
                        new DetailsView.Value("Own fingerprint", shown.currentFp()),
                        new DetailsView.Value("Session",
                                shown.sessionId() == null ? "none" : shown.sessionId().toString()),
                        new DetailsView.Value("Created", Times.exact(shown.created())),
                        new DetailsView.Value("Updated", Times.exact(shown.updated()))),
                List::of));
    }
}
