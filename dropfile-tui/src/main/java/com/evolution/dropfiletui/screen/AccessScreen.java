package com.evolution.dropfiletui.screen;

import com.evolution.dropfile.common.dto.ApiConnectionsAccessInfoResponseDTO;
import com.evolution.dropfiletui.app.UiContext;
import com.evolution.dropfiletui.component.Action;
import com.evolution.dropfiletui.component.Column;
import com.evolution.dropfiletui.component.Cycle;
import com.evolution.dropfiletui.component.DataTable;
import com.evolution.dropfiletui.component.DetailsView;
import com.evolution.dropfiletui.component.QrCode;
import com.evolution.dropfiletui.component.Shortcut;
import com.evolution.dropfiletui.daemon.DaemonApi;
import com.evolution.dropfiletui.text.Times;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** The keys that let a new peer connect. */
public class AccessScreen extends TableScreen<ApiConnectionsAccessInfoResponseDTO> {

    private final DaemonApi daemon;

    private final Clock clock;

    public AccessScreen(UiContext ui, DaemonApi daemon, Failures failures, Clock clock) {
        super("connections access", ui, failures, Duration.ofSeconds(2), daemon::accessKeys, createTable(ui, clock),
                row -> row.id().substring(0, Math.min(12, row.id().length())));
        this.daemon = daemon;
        this.clock = clock;
    }

    // static: it runs before the constructor of the superclass
    private static DataTable<ApiConnectionsAccessInfoResponseDTO> createTable(UiContext ui, Clock clock) {
        Column<ApiConnectionsAccessInfoResponseDTO> id = new Column<>("Id", 0, 20, 64, Column.Fit.END,
                ApiConnectionsAccessInfoResponseDTO::id,
                Comparator.comparing(ApiConnectionsAccessInfoResponseDTO::id));
        Column<ApiConnectionsAccessInfoResponseDTO> left = new Column<>("Time left", 1, 9, 9, Column.Fit.END,
                row -> Times.left(row.expiredAt(), clock.instant()),
                Comparator.comparing(ApiConnectionsAccessInfoResponseDTO::expiredAt));
        Column<ApiConnectionsAccessInfoResponseDTO> created = new Column<>("Created", 2, 16, 16, Column.Fit.END,
                row -> Times.minutes(row.created()),
                Comparator.comparing(ApiConnectionsAccessInfoResponseDTO::created));
        return new DataTable<>(ui.screens().focus(), List.of(id, left, created),
                ApiConnectionsAccessInfoResponseDTO::id, ApiConnectionsAccessInfoResponseDTO::id,
                created.order().reversed(), Comparator.comparingInt(row -> 0),
                "No access keys. Press Ctrl+N to generate one for a new connection.", true);
    }

    @Override
    protected List<Action> sectionActions() {
        boolean current = table().current().isPresent();
        return List.of(
                new Action(Shortcut.OPEN, "show", current, () -> table().current().ifPresent(this::details)),
                new Action(Shortcut.NEW, "generate", !busy(),
                        () -> run("access generate", daemon::generateAccessKey, this::details)),
                new Action(Shortcut.REMOVE, "rm", current && !busy(), () -> confirmBatch("access rm",
                        "Remove these access keys?", "removed", daemon::removeAccessKeys)),
                new Action(Shortcut.REMOVE_ALL, "rm-all", !table().rows().isEmpty() && !busy(),
                        () -> confirmAll("access rm-all", "Remove all access keys?", "All access keys removed",
                                daemon::removeAllAccessKeys)));
    }

    private void details(ApiConnectionsAccessInfoResponseDTO row) {
        Cycle command = new Cycle();
        List<Action> several = commands(row).size() < 2 ? List.of() : List.of(
                new Action(Shortcut.NEXT, "next command", true, command::next),
                new Action(Shortcut.PREVIOUS, "previous command", true, command::previous));
        ui().screens().push(new DetailsScreen<>(ui(), "connections access: details", this, row.id(), row,
                shown -> parts(shown, command), () -> several));
    }

    private List<String> commands(ApiConnectionsAccessInfoResponseDTO row) {
        return row.commands() == null ? List.of() : List.copyOf(row.commands());
    }

    private List<DetailsView.Part> parts(ApiConnectionsAccessInfoResponseDTO row, Cycle cycle) {
        List<DetailsView.Part> parts = new ArrayList<>();
        parts.add(new DetailsView.Value("Access key", row.key()));
        List<String> commands = commands(row);
        if (commands.isEmpty()) {
            parts.add(new DetailsView.Note("This machine has no address in a network."));
        } else {
            int index = cycle.index(commands.size());
            parts.add(new DetailsView.Value("Command %d of %d".formatted(index + 1, commands.size()),
                    commands.get(index)));
            parts.add(new DetailsView.Picture(new QrCode(commands.get(index))));
        }
        parts.add(new DetailsView.Value("Time left", Times.left(row.expiredAt(), clock.instant())));
        parts.add(new DetailsView.Note("In dropft on the other machine: connections trusted-out, Ctrl+N connect, "
                + "then the address from the command and this key."));
        parts.add(new DetailsView.Value("Id", row.id()));
        parts.add(new DetailsView.Value("Created", Times.exact(row.created())));
        return parts;
    }
}
