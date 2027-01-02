package com.evolution.dropfiletui.screen;

import com.evolution.dropfile.common.dto.ApiConnectionsBrowseLsResponseDTO;
import com.evolution.dropfiletui.app.BackgroundTasks;
import com.evolution.dropfiletui.app.UiContext;
import com.evolution.dropfiletui.component.Action;
import com.evolution.dropfiletui.component.Column;
import com.evolution.dropfiletui.component.DataTable;
import com.evolution.dropfiletui.component.DetailsView;
import com.evolution.dropfiletui.component.FormDialog;
import com.evolution.dropfiletui.component.FormField;
import com.evolution.dropfiletui.component.Shortcut;
import com.evolution.dropfiletui.daemon.DaemonApi;
import com.evolution.dropfiletui.daemon.DaemonException;
import com.evolution.dropfiletui.text.DisplaySize;
import com.evolution.dropfiletui.text.Times;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;

/** The files the current peer shares. */
public class BrowseScreen extends TableScreen<ApiConnectionsBrowseLsResponseDTO> {

    private final DaemonApi daemon;

    private final Failures failures;

    public BrowseScreen(UiContext ui, DaemonApi daemon, Failures failures) {
        super("connections browse", ui, failures, Duration.ofSeconds(10), load(daemon), createTable(ui),
                ApiConnectionsBrowseLsResponseDTO::alias);
        this.daemon = daemon;
        this.failures = failures;
    }

    // static: these run before the constructor of the superclass

    // without a peer the daemon answers 400 and logs a stack trace, so it is not asked
    private static Callable<List<ApiConnectionsBrowseLsResponseDTO>> load(DaemonApi daemon) {
        return () -> {
            if (daemon.trustedOut().isEmpty()) {
                throw new DaemonException(DaemonException.Kind.REFUSED,
                        "There is no connection. Connect to a peer in connections trusted-out first", null);
            }
            return daemon.remoteFiles();
        };
    }

    private static DataTable<ApiConnectionsBrowseLsResponseDTO> createTable(UiContext ui) {
        Column<ApiConnectionsBrowseLsResponseDTO> alias = new Column<>("Alias", 0, 20, 60, Column.Fit.MIDDLE,
                ApiConnectionsBrowseLsResponseDTO::alias,
                Comparator.comparing(ApiConnectionsBrowseLsResponseDTO::alias, String.CASE_INSENSITIVE_ORDER));
        Column<ApiConnectionsBrowseLsResponseDTO> size = new Column<>("Size", 1, 9, 9, Column.Fit.END,
                ApiConnectionsBrowseLsResponseDTO::size, Comparator.comparingLong(row -> DisplaySize.bytes(row.size())));
        Column<ApiConnectionsBrowseLsResponseDTO> id = new Column<>("Id", 2, 12, 12, Column.Fit.END,
                ApiConnectionsBrowseLsResponseDTO::id, Comparator.comparing(ApiConnectionsBrowseLsResponseDTO::id));
        Column<ApiConnectionsBrowseLsResponseDTO> created = new Column<>("Created", 3, 16, 16, Column.Fit.END,
                row -> Times.minutes(row.created()),
                Comparator.comparing(ApiConnectionsBrowseLsResponseDTO::created));
        return new DataTable<>(ui.screens().focus(), List.of(alias, size, id, created),
                ApiConnectionsBrowseLsResponseDTO::id, row -> row.alias() + "\n" + row.id(),
                alias.order(), Comparator.comparingInt(row -> 0), "The peer shares no files.", true);
    }

    @Override
    protected List<Action> sectionActions() {
        boolean current = table().current().isPresent();
        return List.of(
                new Action(Shortcut.OPEN, "details", current, () -> table().current().ifPresent(this::details)),
                new Action(Shortcut.NEW, "get", current && !busy(), this::get));
    }

    // one row has a form for the file name; several rows keep the names of the peer
    private void get() {
        List<ApiConnectionsBrowseLsResponseDTO> chosen = table().selection();
        if (chosen.size() == 1) {
            ask(chosen.getFirst());
            return;
        }
        Map<String, String> names = names(chosen);
        table().clearMarks();
        runEach("browse get", "started", names, id -> daemon.download(id, null));
    }

    private void ask(ApiConnectionsBrowseLsResponseDTO row) {
        FormField.Text name = new FormField.Text("File name", row.alias(), false)
                .checkedBy(value -> value.isBlank() ? "File name cannot be empty" : null);
        List<FormDialog> form = new ArrayList<>();
        form.add(new FormDialog(ui().screens(), "browse get", List.of(row.alias(), row.size()), List.of(name), 10,
                "Get", null, () -> start(form.getFirst(), row.id(), name.value())));
        ui().screens().push(form.getFirst());
    }

    private void start(FormDialog form, String id, String fileName) {
        BackgroundTasks.Task task = ui().tasks().run(
                () -> daemon.download(id, fileName),
                answer -> {
                    form.close();
                    table().clearMarks();
                    ui().messages().show("Download started: " + answer.filename());
                },
                failure -> {
                    form.showReady();
                    failures.show("browse get", failure);
                });
        form.showBusy("Starting...", task::cancel);
    }

    private void details(ApiConnectionsBrowseLsResponseDTO row) {
        ui().screens().push(new DetailsScreen<>(ui(), "connections browse: details", this, row.id(), row,
                shown -> List.of(
                        new DetailsView.Value("Alias", shown.alias()),
                        new DetailsView.Value("Id", shown.id()),
                        new DetailsView.Value("Size", shown.size()),
                        new DetailsView.Value("Peer", shown.fingerprint()),
                        new DetailsView.Value("Created", Times.exact(shown.created()))),
                List::of));
    }
}
