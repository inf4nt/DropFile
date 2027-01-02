package com.evolution.dropfiletui.screen;

import com.evolution.dropfile.common.dto.ApiDownloadLsDTO;
import com.evolution.dropfiletui.app.UiContext;
import com.evolution.dropfiletui.component.Action;
import com.evolution.dropfiletui.component.ChoiceDialog;
import com.evolution.dropfiletui.component.Column;
import com.evolution.dropfiletui.component.DataTable;
import com.evolution.dropfiletui.component.DetailsView;
import com.evolution.dropfiletui.component.Shortcut;
import com.evolution.dropfiletui.daemon.DaemonApi;
import com.evolution.dropfiletui.text.DisplaySize;
import com.evolution.dropfiletui.text.Times;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Downloads and their progress. */
public class DownloadScreen extends TableScreen<ApiDownloadLsDTO.Response> {

    /** "1.40GB/55.50MB (3.88%)" or "4.88KB (100%)"; the third form of the daemon is "0%". */
    private static final Pattern PROGRESS = Pattern.compile("([^/(]+?)(?:/[^(]*)? \\((\\d+(?:\\.\\d+)?%)\\)");

    private final DaemonApi daemon;

    /** Null shows all. */
    private ApiDownloadLsDTO.Status status;

    public DownloadScreen(UiContext ui, DaemonApi daemon, Failures failures) {
        super("connections download", ui, failures, Duration.ofSeconds(1), daemon::downloads, createTable(ui),
                DownloadScreen::name);
        this.daemon = daemon;
    }

    // static: these run before the constructor of the superclass
    private static String name(ApiDownloadLsDTO.Response row) {
        String file = row.file();
        return file.substring(Math.max(file.lastIndexOf('/'), file.lastIndexOf('\\')) + 1);
    }

    private static String done(ApiDownloadLsDTO.Response row) {
        Matcher matcher = PROGRESS.matcher(row.progress());
        if (matcher.matches()) {
            return matcher.group(2);
        }
        return row.progress().equals("0%") ? "0%" : "";
    }

    private static String size(ApiDownloadLsDTO.Response row) {
        Matcher matcher = PROGRESS.matcher(row.progress());
        return matcher.matches() ? matcher.group(1) : "";
    }

    private static double percent(ApiDownloadLsDTO.Response row) {
        String done = done(row);
        return done.isEmpty() ? -1 : Double.parseDouble(done.substring(0, done.length() - 1));
    }

    private static String speed(ApiDownloadLsDTO.Response row) {
        return row.speed() == null ? "" : row.speed() + "/s";
    }

    private static DataTable<ApiDownloadLsDTO.Response> createTable(UiContext ui) {
        Column<ApiDownloadLsDTO.Response> file = new Column<>("File", 0, 18, 60, Column.Fit.MIDDLE,
                DownloadScreen::name, Comparator.comparing(DownloadScreen::name, String.CASE_INSENSITIVE_ORDER));
        Column<ApiDownloadLsDTO.Response> done = new Column<>("Done", 1, 7, 7, Column.Fit.END,
                DownloadScreen::done, Comparator.comparingDouble(DownloadScreen::percent));
        Column<ApiDownloadLsDTO.Response> status = new Column<>("Status", 2, 11, 11, Column.Fit.END,
                row -> row.status().name(), Comparator.comparing(ApiDownloadLsDTO.Response::status));
        Column<ApiDownloadLsDTO.Response> speed = new Column<>("Speed", 3, 10, 10, Column.Fit.END,
                DownloadScreen::speed, Comparator.comparingLong(row -> DisplaySize.bytes(row.speed())));
        Column<ApiDownloadLsDTO.Response> size = new Column<>("Size", 4, 9, 9, Column.Fit.END,
                DownloadScreen::size, Comparator.comparingLong(row -> DisplaySize.bytes(size(row))));
        Column<ApiDownloadLsDTO.Response> updated = new Column<>("Updated", 5, 16, 16, Column.Fit.END,
                row -> Times.minutes(row.updated()), Comparator.comparing(ApiDownloadLsDTO.Response::updated));
        Comparator<ApiDownloadLsDTO.Response> newestFirst =
                Comparator.comparing(ApiDownloadLsDTO.Response::created).reversed();
        return new DataTable<>(ui.screens().focus(), List.of(file, done, status, speed, size, updated),
                ApiDownloadLsDTO.Response::operation, row -> row.file() + "\n" + row.operation(),
                newestFirst, Comparator.comparingInt(row -> 0),
                "No downloads. Files of a peer are in connections browse.", true);
    }

    @Override
    public String title() {
        return status == null ? super.title() : super.title() + ": " + status;
    }

    @Override
    protected List<Action> sectionActions() {
        boolean current = table().current().isPresent();
        return List.of(
                new Action(Shortcut.OPEN, "details", current, () -> table().current().ifPresent(this::details)),
                new Action(Shortcut.REMOVE, "kill", current && !busy(), () -> confirmBatch("download kill",
                        "Stop these downloads and delete their files? Files that are complete are deleted too.",
                        "killed", daemon::killDownloads)),
                new Action(Shortcut.REMOVE_ALL, "kill-all", !table().rows().isEmpty() && !busy(),
                        () -> confirmAll("download kill-all",
                                "Stop all downloads and delete their files? Files that are complete are deleted too.",
                                "All downloads killed", daemon::killAllDownloads)),
                new Action(Shortcut.STATUS, "status", true, this::chooseStatus));
    }

    private void chooseStatus() {
        List<String> options = new ArrayList<>(List.of("all"));
        Arrays.stream(ApiDownloadLsDTO.Status.values()).forEach(value -> options.add(value.name()));
        ui().screens().push(new ChoiceDialog(ui().screens(), "Status", List.of(), options,
                status == null ? 0 : status.ordinal() + 1, index -> {
            status = index == 0 ? null : ApiDownloadLsDTO.Status.values()[index - 1];
            table().showOnly(row -> status == null || row.status() == status);
        }));
    }

    private void details(ApiDownloadLsDTO.Response row) {
        ui().screens().push(new DetailsScreen<>(ui(), "connections download: details", this, row.operation(), row,
                this::parts, List::of));
    }

    private List<DetailsView.Part> parts(ApiDownloadLsDTO.Response row) {
        return List.of(
                new DetailsView.Value("File", row.file()),
                new DetailsView.Value("Operation", row.operation()),
                new DetailsView.Value("Status", row.status().name()),
                new DetailsView.Value("Progress", row.progress()),
                new DetailsView.Value("Speed", speed(row)),
                new DetailsView.Value("On the disk", Boolean.TRUE.equals(row.accessible()) ? "yes" : "no"),
                new DetailsView.Value("Peer", row.fingerprint()),
                new DetailsView.Value("File id", row.fileId()),
                new DetailsView.Value("Created", Times.exact(row.created())),
                new DetailsView.Value("Updated", Times.exact(row.updated())));
    }
}
