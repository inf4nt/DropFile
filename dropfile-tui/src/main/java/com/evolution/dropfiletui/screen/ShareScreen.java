package com.evolution.dropfiletui.screen;

import com.evolution.dropfile.common.dto.ApiConnectionsShareLsResponseDTO;
import com.evolution.dropfiletui.app.UiContext;
import com.evolution.dropfiletui.component.Action;
import com.evolution.dropfiletui.component.Column;
import com.evolution.dropfiletui.component.ConfirmDialog;
import com.evolution.dropfiletui.component.DataTable;
import com.evolution.dropfiletui.component.DetailsView;
import com.evolution.dropfiletui.component.FormDialog;
import com.evolution.dropfiletui.component.FormField;
import com.evolution.dropfiletui.component.Shortcut;
import com.evolution.dropfiletui.daemon.DaemonApi;
import com.evolution.dropfiletui.file.FilePicker;
import com.evolution.dropfiletui.file.LocalFiles;
import com.evolution.dropfiletui.text.DisplaySize;
import com.evolution.dropfiletui.text.Times;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** The files that trusted peers may download. */
public class ShareScreen extends TableScreen<ApiConnectionsShareLsResponseDTO> {

    private static final long MAX_TIMEOUT = 86_400_000;

    private final DaemonApi daemon;

    private final LocalFiles files;

    private final ShareAdds adds;

    public ShareScreen(UiContext ui, DaemonApi daemon, Failures failures, LocalFiles files, ShareAdds adds) {
        super("connections share", ui, failures, Duration.ofSeconds(2), daemon::shares, createTable(ui),
                ApiConnectionsShareLsResponseDTO::alias);
        this.daemon = daemon;
        this.files = files;
        this.adds = adds;
    }

    // static: it runs before the constructor of the superclass
    private static DataTable<ApiConnectionsShareLsResponseDTO> createTable(UiContext ui) {
        Column<ApiConnectionsShareLsResponseDTO> alias = new Column<>("Alias", 0, 20, 60, Column.Fit.MIDDLE,
                ApiConnectionsShareLsResponseDTO::alias,
                Comparator.comparing(ApiConnectionsShareLsResponseDTO::alias, String.CASE_INSENSITIVE_ORDER));
        Column<ApiConnectionsShareLsResponseDTO> size = new Column<>("Size", 1, 9, 9, Column.Fit.END,
                ApiConnectionsShareLsResponseDTO::size,
                Comparator.comparingLong(row -> DisplaySize.bytes(row.size())));
        Column<ApiConnectionsShareLsResponseDTO> state = new Column<>("State", 2, 7, 7, Column.Fit.END,
                row -> row.accessible() ? "ok" : "broken",
                Comparator.comparing(ApiConnectionsShareLsResponseDTO::accessible));
        Column<ApiConnectionsShareLsResponseDTO> id = new Column<>("Id", 3, 12, 12, Column.Fit.END,
                ApiConnectionsShareLsResponseDTO::id, Comparator.comparing(ApiConnectionsShareLsResponseDTO::id));
        Column<ApiConnectionsShareLsResponseDTO> created = new Column<>("Created", 4, 16, 16, Column.Fit.END,
                row -> Times.minutes(row.created()),
                Comparator.comparing(ApiConnectionsShareLsResponseDTO::created));
        return new DataTable<>(ui.screens().focus(), List.of(alias, size, state, id, created),
                ApiConnectionsShareLsResponseDTO::id,
                row -> row.alias() + "\n" + row.resourcePath(),
                created.order().reversed(), Comparator.comparingInt(row -> 0),
                "Nothing is shared. Press Ctrl+N to choose a file.", true);
    }

    @Override
    public String status() {
        String status = super.status();
        return status.isEmpty() ? adds.status() : status;
    }

    @Override
    protected List<Action> sectionActions() {
        boolean current = table().current().isPresent();
        return List.of(
                new Action(Shortcut.OPEN, "details", current, this::details),
                new Action(Shortcut.NEW, "add", true, this::chooseFile),
                new Action(Shortcut.REMOVE, "rm", current && !busy(), () -> confirmBatch("share rm",
                        "Remove these files from the shared files? The files stay on the disk.", "removed",
                        daemon::removeShares)),
                new Action(Shortcut.REMOVE_ALL, "rm-all", !table().rows().isEmpty() && !busy(),
                        () -> confirmAll("share rm-all",
                                "Remove all files from the shared files? The files stay on the disk.",
                                "All shared files removed", daemon::removeAllShares)));
    }

    private void details() {
        table().current().ifPresent(row -> ui().screens().push(new DetailsScreen<>(ui(), "connections share: details",
                this, row.id(), row, this::parts, List::of)));
    }

    private List<DetailsView.Part> parts(ApiConnectionsShareLsResponseDTO row) {
        return List.of(
                new DetailsView.Value("Alias", row.alias()),
                new DetailsView.Value("Id", row.id()),
                new DetailsView.Value("Size", row.size()),
                new DetailsView.Value("State", row.accessible() ? "ok" : "missing or changed since it was added"),
                new DetailsView.Value("Path", row.resourcePath()),
                new DetailsView.Value("Real path", row.resourceRealPath()),
                new DetailsView.Value("SHA-256", row.hash()),
                new DetailsView.Value("Created", Times.exact(row.created())));
    }

    private void chooseFile() {
        ui().screens().push(new FilePicker("share add: choose a file", FilePicker.Mode.FILE, files, ui(),
                this::fill));
    }

    private void fill(Path file) {
        FormField.Text alias = new FormField.Text("Alias", "", false);
        FormField.Text timeout = new FormField.Text("Timeout, ms", "600000", false).checkedBy(this::checkTimeout);
        List<FormDialog> form = new ArrayList<>();
        form.add(new FormDialog(ui().screens(), "share add", List.of(file.toString()), List.of(alias, timeout), 12,
                "Add", null, () -> {
            form.getFirst().close();
            ask(new ShareAdds.Request(file, alias.value().isEmpty() ? null : alias.value(),
                    timeout.value().isEmpty() ? null : Long.valueOf(timeout.value())));
        }));
        ui().screens().push(form.getFirst());
    }

    private String checkTimeout(String value) {
        boolean fine = value.isEmpty()
                || value.matches("\\d{1,8}") && Long.parseLong(value) >= 1 && Long.parseLong(value) <= MAX_TIMEOUT;
        return fine ? null : "Timeout must be 1 to 86400000 milliseconds";
    }

    private void ask(ShareAdds.Request request) {
        ui().screens().push(new ConfirmDialog(ui().screens(), "share add",
                "The daemon calculates the SHA-256 checksum of the file first. Do not turn off the screen until "
                        + "this is done. Add the file?",
                List.of(request.name()), 0, () -> adds.add(request)));
    }
}
