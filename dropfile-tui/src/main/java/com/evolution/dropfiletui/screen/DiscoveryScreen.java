package com.evolution.dropfiletui.screen;

import com.evolution.dropfile.common.dto.ApiConnectionsDiscoveryLsResponseDTO;
import com.evolution.dropfiletui.app.UiContext;
import com.evolution.dropfiletui.component.Action;
import com.evolution.dropfiletui.component.ChoiceDialog;
import com.evolution.dropfiletui.component.Column;
import com.evolution.dropfiletui.component.DataTable;
import com.evolution.dropfiletui.component.DetailsView;
import com.evolution.dropfiletui.component.Shortcut;
import com.evolution.dropfiletui.daemon.DaemonApi;
import com.evolution.dropfiletui.daemon.TrustedPeer;
import com.evolution.dropfiletui.text.Times;

import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

/** Trusted nodes that announced themselves in this network. */
public class DiscoveryScreen extends TableScreen<ApiConnectionsDiscoveryLsResponseDTO> {

    private final DaemonApi daemon;

    private final Failures failures;

    public DiscoveryScreen(UiContext ui, DaemonApi daemon, Failures failures) {
        super("connections discovery", ui, failures, Duration.ofSeconds(2), daemon::discovered, createTable(ui),
                DiscoveryScreen::name);
        this.daemon = daemon;
        this.failures = failures;
    }

    // static: these run before the constructor of the superclass
    private static List<String> addresses(ApiConnectionsDiscoveryLsResponseDTO row) {
        return row.address().stream().map(URI::toString).sorted().toList();
    }

    private static String name(ApiConnectionsDiscoveryLsResponseDTO row) {
        List<String> addresses = addresses(row);
        if (addresses.isEmpty()) {
            return "";
        }
        return addresses.size() == 1 ? addresses.getFirst() : addresses.getFirst() + " +" + (addresses.size() - 1);
    }

    private static DataTable<ApiConnectionsDiscoveryLsResponseDTO> createTable(UiContext ui) {
        Column<ApiConnectionsDiscoveryLsResponseDTO> address = new Column<>("Address", 0, 22, 60, Column.Fit.MIDDLE,
                DiscoveryScreen::name, Comparator.comparing(DiscoveryScreen::name));
        Column<ApiConnectionsDiscoveryLsResponseDTO> peer = new Column<>("Peer", 1, 12, 12, Column.Fit.END,
                ApiConnectionsDiscoveryLsResponseDTO::fingerprint,
                Comparator.comparing(ApiConnectionsDiscoveryLsResponseDTO::fingerprint));
        Column<ApiConnectionsDiscoveryLsResponseDTO> since = new Column<>("Since", 2, 16, 16, Column.Fit.END,
                row -> Times.minutes(row.created()),
                Comparator.comparing(ApiConnectionsDiscoveryLsResponseDTO::created));
        return new DataTable<>(ui.screens().focus(), List.of(address, peer, since),
                ApiConnectionsDiscoveryLsResponseDTO::fingerprint,
                row -> String.join("\n", addresses(row)) + "\n" + row.fingerprint(),
                since.order().reversed(), Comparator.comparingInt(row -> 0),
                "No known peer has announced itself in this network. Only peers of connections trusted-out can "
                        + "appear here.", false);
    }

    @Override
    protected List<Action> sectionActions() {
        Optional<ApiConnectionsDiscoveryLsResponseDTO> row = table().current();
        return List.of(
                new Action(Shortcut.OPEN, "details", row.isPresent(), () -> row.ifPresent(this::details)),
                new Action(Shortcut.NEW, "connect", row.isPresent() && !busy(), () -> row.ifPresent(this::connect)));
    }

    private void connect(ApiConnectionsDiscoveryLsResponseDTO row) {
        List<String> addresses = addresses(row);
        if (addresses.size() == 1) {
            open(row, addresses.getFirst());
            return;
        }
        ui().screens().push(new ChoiceDialog(ui().screens(), "Address", List.of(), addresses, 0,
                index -> open(row, addresses.get(index))));
    }

    // the form offers the trusted peer that this node is, if it is one
    private void open(ApiConnectionsDiscoveryLsResponseDTO row, String address) {
        run("connect", daemon::trustedOut, peers -> {
            Optional<TrustedPeer> known = known(peers, row.fingerprint());
            new ConnectForm(ui(), daemon, failures, address, known, !peers.isEmpty(), this::refreshNow, known)
                    .open();
        });
    }

    private Optional<TrustedPeer> known(List<TrustedPeer> peers, String nodeFingerprint) {
        List<TrustedPeer> same = new ArrayList<>(peers.stream()
                .filter(peer -> nodeFingerprint.equals(peer.latest().remoteNodeFp()))
                .collect(Collectors.toList()));
        same.sort(Comparator.comparing((TrustedPeer peer) -> peer.latest().updated()).reversed());
        return same.stream().findFirst();
    }

    private void details(ApiConnectionsDiscoveryLsResponseDTO row) {
        ui().screens().push(new DetailsScreen<>(ui(), "connections discovery: details", this, row.fingerprint(), row,
                this::parts, List::of));
    }

    private List<DetailsView.Part> parts(ApiConnectionsDiscoveryLsResponseDTO row) {
        List<DetailsView.Part> parts = new ArrayList<>();
        addresses(row).forEach(address -> parts.add(new DetailsView.Value("Address", address)));
        parts.add(new DetailsView.Value("Node fingerprint", row.fingerprint()));
        parts.add(new DetailsView.Value("Since", Times.exact(row.created())));
        return parts;
    }
}
