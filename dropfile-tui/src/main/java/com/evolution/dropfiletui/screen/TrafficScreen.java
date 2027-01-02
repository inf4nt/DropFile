package com.evolution.dropfiletui.screen;

import com.evolution.dropfile.common.dto.TunnelTrafficResponseDTO;
import com.evolution.dropfiletui.app.UiContext;
import com.evolution.dropfiletui.component.Action;
import com.evolution.dropfiletui.component.Column;
import com.evolution.dropfiletui.component.DataTable;
import com.evolution.dropfiletui.component.DetailsView;
import com.evolution.dropfiletui.component.Shortcut;
import com.evolution.dropfiletui.daemon.DaemonApi;
import com.evolution.dropfiletui.text.DisplaySize;

import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.function.Function;

/** Speed and totals per peer. */
public class TrafficScreen extends TableScreen<TunnelTrafficResponseDTO> {

    public TrafficScreen(UiContext ui, DaemonApi daemon, Failures failures) {
        super("connections traffic", ui, failures, Duration.ofSeconds(1), daemon::traffic, createTable(ui),
                TunnelTrafficResponseDTO::fingerprint);
    }

    // static: these run before the constructor of the superclass
    private static String speed(String value) {
        return value + "/s";
    }

    private static Column<TunnelTrafficResponseDTO> size(String title, int priority, int width,
                                                         Function<TunnelTrafficResponseDTO, String> text,
                                                         Function<TunnelTrafficResponseDTO, String> value) {
        return new Column<>(title, priority, width, width, Column.Fit.END, text,
                Comparator.comparingLong(row -> DisplaySize.bytes(value.apply(row))));
    }

    private static DataTable<TunnelTrafficResponseDTO> createTable(UiContext ui) {
        Column<TunnelTrafficResponseDTO> peer = new Column<>("Peer", 0, 12, 64, Column.Fit.END,
                TunnelTrafficResponseDTO::fingerprint,
                Comparator.comparing(TunnelTrafficResponseDTO::fingerprint));
        return new DataTable<>(ui.screens().focus(), List.of(
                peer,
                size("Download", 1, 10, row -> speed(row.download()), TunnelTrafficResponseDTO::download),
                size("Upload", 2, 10, row -> speed(row.upload()), TunnelTrafficResponseDTO::upload),
                size("Total down", 3, 10, TunnelTrafficResponseDTO::totalDownload,
                        TunnelTrafficResponseDTO::totalDownload),
                size("Total up", 4, 9, TunnelTrafficResponseDTO::totalUpload, TunnelTrafficResponseDTO::totalUpload)),
                TunnelTrafficResponseDTO::fingerprint, TunnelTrafficResponseDTO::fingerprint,
                peer.order(), Comparator.comparingInt(row -> 0), "No traffic yet.", false);
    }

    @Override
    protected List<Action> sectionActions() {
        boolean current = table().current().isPresent();
        return List.of(new Action(Shortcut.OPEN, "details", current,
                () -> table().current().ifPresent(this::details)));
    }

    private void details(TunnelTrafficResponseDTO row) {
        ui().screens().push(new DetailsScreen<>(ui(), "connections traffic: details", this, row.fingerprint(), row,
                shown -> List.of(
                        new DetailsView.Value("Peer", shown.fingerprint()),
                        new DetailsView.Value("Download", speed(shown.download())),
                        new DetailsView.Value("Upload", speed(shown.upload())),
                        new DetailsView.Value("Total down", shown.totalDownload()),
                        new DetailsView.Value("Total up", shown.totalUpload())),
                List::of));
    }
}
