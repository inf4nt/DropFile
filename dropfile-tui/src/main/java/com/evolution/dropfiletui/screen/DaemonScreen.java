package com.evolution.dropfiletui.screen;

import com.evolution.dropfile.common.dto.DaemonInfoResponseDTO;
import com.evolution.dropfiletui.app.UiContext;
import com.evolution.dropfiletui.component.Action;
import com.evolution.dropfiletui.component.ConfirmDialog;
import com.evolution.dropfiletui.component.DetailsView;
import com.evolution.dropfiletui.component.Shortcut;
import com.evolution.dropfiletui.config.TuiApplicationProperties;
import com.evolution.dropfiletui.daemon.DaemonApi;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** What the daemon says about itself, and what can be done to it. */
public class DaemonScreen extends InfoScreen<DaemonInfoResponseDTO> {

    private final DaemonApi daemon;

    private final TuiApplicationProperties properties;

    public DaemonScreen(UiContext ui, DaemonApi daemon, Failures failures, TuiApplicationProperties properties) {
        super("daemon", ui, failures, Duration.ofSeconds(5), daemon::info);
        this.daemon = daemon;
        this.properties = properties;
    }

    @Override
    protected List<DetailsView.Part> parts(DaemonInfoResponseDTO info) {
        List<DetailsView.Part> parts = new ArrayList<>();
        String version = DaemonScreen.class.getPackage().getImplementationVersion();
        parts.add(new DetailsView.Value("dropft", version == null ? "development" : version));
        parts.add(new DetailsView.Value("Address", properties.daemonHost + ":" + properties.daemonPort));
        parts.add(new DetailsView.Value("Secrets folder",
                properties.daemonSecretsDirectory.toAbsolutePath().toString()));
        parts.add(new DetailsView.Value("Seed folder",
                properties.daemonInstallationSeedDirectory.toAbsolutePath().toString()));
        if (info.interfaces() != null) {
            info.interfaces().forEach((kind, addresses) -> addresses.forEach(address ->
                    parts.add(new DetailsView.Value(kind, "%s  %s".formatted(
                            address.getOrDefault("inetAddress", ""), address.getOrDefault("display", ""))))));
        }
        add(parts, info.configuration());
        add(parts, info.systemInfo());
        return parts;
    }

    private void add(List<DetailsView.Part> parts, Map<String, String> values) {
        if (values != null) {
            values.forEach((key, value) -> parts.add(new DetailsView.Value(key, String.valueOf(value))));
        }
    }

    @Override
    protected String hint() {
        return "The daemon says nothing about itself";
    }

    @Override
    public List<Action> actions() {
        return List.of(
                new Action(Shortcut.NONE, "shutdown", !busy(), this::askShutdown),
                new Action(Shortcut.NONE, "cache-reset", !busy(),
                        () -> execute("cache-reset", "The caches are reset", daemon::resetCaches)),
                new Action(Shortcut.NONE, "gc", !busy(),
                        () -> execute("gc", "Stale state is removed", daemon::collectGarbage)),
                new Action(Shortcut.REFRESH, "refresh", true, this::refreshNow));
    }

    private void askShutdown() {
        ui().screens().push(new ConfirmDialog(ui().screens(), "shutdown",
                "Stop the daemon? Running downloads stop, and access keys and quickshare links are lost.", List.of(), 0,
                () -> execute("shutdown", "The daemon is stopping", daemon::shutdownDaemon)));
    }
}
