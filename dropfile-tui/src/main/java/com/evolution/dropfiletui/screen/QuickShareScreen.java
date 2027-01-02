package com.evolution.dropfiletui.screen;

import com.evolution.dropfile.common.dto.ApiQuickShareLsResponseDTO;
import com.evolution.dropfiletui.app.BackgroundTasks;
import com.evolution.dropfiletui.app.UiContext;
import com.evolution.dropfiletui.component.Action;
import com.evolution.dropfiletui.component.Column;
import com.evolution.dropfiletui.component.Cycle;
import com.evolution.dropfiletui.component.DataTable;
import com.evolution.dropfiletui.component.DetailsView;
import com.evolution.dropfiletui.component.FormDialog;
import com.evolution.dropfiletui.component.FormField;
import com.evolution.dropfiletui.component.QrCode;
import com.evolution.dropfiletui.component.Shortcut;
import com.evolution.dropfiletui.daemon.DaemonApi;
import com.evolution.dropfiletui.file.FilePicker;
import com.evolution.dropfiletui.file.LocalFiles;
import com.evolution.dropfiletui.text.DisplaySize;
import com.evolution.dropfiletui.text.Times;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Links that serve a file or a folder to a browser. */
public class QuickShareScreen extends TableScreen<ApiQuickShareLsResponseDTO> {

    private record Link(String kind, String address) {
    }

    private final DaemonApi daemon;

    private final Failures failures;

    private final LocalFiles files;

    private final Clock clock;

    public QuickShareScreen(UiContext ui, DaemonApi daemon, Failures failures, LocalFiles files, Clock clock) {
        super("quickshare", ui, failures, Duration.ofSeconds(5), daemon::quickShares, createTable(ui, clock),
                QuickShareScreen::name);
        this.daemon = daemon;
        this.failures = failures;
        this.files = files;
        this.clock = clock;
    }

    // static: these run before the constructor of the superclass
    private static String name(ApiQuickShareLsResponseDTO row) {
        String path = row.resourcePath().replaceAll("[/\\\\]+$", "");
        String name = path.substring(Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\')) + 1);
        return row.directory() ? name + "/" : name;
    }

    private static String timeLeft(ApiQuickShareLsResponseDTO row, Clock clock) {
        String left = Times.left(row.expiredAt(), clock.instant());
        return row.expired() && !left.equals("expired") ? "used" : left;
    }

    private static String options(ApiQuickShareLsResponseDTO row) {
        if (row.singleUse()) {
            return row.secure() ? "single, secure" : "single";
        }
        return row.secure() ? "secure" : "";
    }

    private static DataTable<ApiQuickShareLsResponseDTO> createTable(UiContext ui, Clock clock) {
        Column<ApiQuickShareLsResponseDTO> name = new Column<>("Name", 0, 20, 60, Column.Fit.MIDDLE,
                QuickShareScreen::name, Comparator.comparing(QuickShareScreen::name, String.CASE_INSENSITIVE_ORDER));
        Column<ApiQuickShareLsResponseDTO> left = new Column<>("Time left", 1, 9, 9, Column.Fit.END,
                row -> timeLeft(row, clock), Comparator.comparing(ApiQuickShareLsResponseDTO::expiredAt));
        Column<ApiQuickShareLsResponseDTO> size = new Column<>("Size", 2, 9, 9, Column.Fit.END,
                ApiQuickShareLsResponseDTO::size, Comparator.comparingLong(row -> DisplaySize.bytes(row.size())));
        Column<ApiQuickShareLsResponseDTO> options = new Column<>("Options", 3, 14, 14, Column.Fit.END,
                QuickShareScreen::options, Comparator.comparing(QuickShareScreen::options));
        Column<ApiQuickShareLsResponseDTO> id = new Column<>("Id", 4, 12, 12, Column.Fit.END,
                ApiQuickShareLsResponseDTO::id, Comparator.comparing(ApiQuickShareLsResponseDTO::id));
        Comparator<ApiQuickShareLsResponseDTO> newestFirst =
                Comparator.comparing(ApiQuickShareLsResponseDTO::created).reversed();
        return new DataTable<>(ui.screens().focus(), List.of(name, left, size, options, id),
                ApiQuickShareLsResponseDTO::id,
                row -> row.resourcePath() + "\n" + row.id(),
                newestFirst, Comparator.comparingInt(row -> 0),
                "No links. Press Ctrl+N to choose a file or a folder.", true);
    }

    @Override
    protected List<Action> sectionActions() {
        boolean current = table().current().isPresent();
        return List.of(
                new Action(Shortcut.OPEN, "show", current, () -> table().current().ifPresent(this::details)),
                new Action(Shortcut.NEW, "add", !busy(), this::choose),
                new Action(Shortcut.REMOVE, "rm", current && !busy(), () -> confirmBatch("quickshare rm",
                        "Remove these links? Downloads that are already running go on.", "removed",
                        daemon::removeQuickShares)),
                new Action(Shortcut.REMOVE_ALL, "rm-all", !table().rows().isEmpty() && !busy(),
                        () -> confirmAll("quickshare rm-all",
                                "Remove all links? Downloads that are already running go on.",
                                "All links removed", daemon::removeAllQuickShares)));
    }

    private void choose() {
        ui().screens().push(new FilePicker("quickshare add: choose a file or a folder",
                FilePicker.Mode.FILE_OR_DIRECTORY, files, ui(), this::fill));
    }

    private void fill(Path path) {
        FormField.Check singleUse = new FormField.Check("Single use", true);
        FormField.Check secure = new FormField.Check("Secure (ZIP with a password)", true);
        FormField.Text password = new FormField.Text("Password", "", true);
        password.visibleWhen(secure::value);
        List<FormDialog> form = new ArrayList<>();
        form.add(new FormDialog(ui().screens(), "quickshare add", List.of(path.toString()),
                List.of(singleUse, secure, password), 28, "Add", null, () -> add(form.getFirst(), path,
                singleUse.value(), secure.value(),
                // never an empty text: the daemon would encrypt with the empty password
                secure.value() && !password.value().isEmpty() ? password.value() : null)));
        ui().screens().push(form.getFirst());
    }

    private void add(FormDialog form, Path path, boolean singleUse, boolean secure, String password) {
        BackgroundTasks.Task task = ui().tasks().run(
                () -> daemon.quickShare(path, singleUse, secure, password),
                link -> {
                    form.close();
                    refreshNow();
                    details(link);
                },
                failure -> {
                    form.showReady();
                    failures.show("quickshare add", failure);
                });
        form.showBusy("Adding...", task::cancel);
    }

    private void details(ApiQuickShareLsResponseDTO row) {
        Cycle link = new Cycle();
        ui().screens().push(new DetailsScreen<>(ui(), "quickshare: details", this, row.id(), row,
                shown -> parts(shown, link), () -> linkActions(row.id(), row, link)));
    }

    private List<Action> linkActions(String id, ApiQuickShareLsResponseDTO first, Cycle link) {
        if (links(row(id).orElse(first)).size() < 2) {
            return List.of();
        }
        return List.of(
                new Action(Shortcut.NEXT, "next link", true, link::next),
                new Action(Shortcut.PREVIOUS, "previous link", true, link::previous));
    }

    private List<Link> links(ApiQuickShareLsResponseDTO row) {
        List<Link> links = new ArrayList<>();
        if (row.external() != null) {
            links.add(new Link("external", row.external()));
        }
        if (row.wireless() != null) {
            row.wireless().forEach(address -> links.add(new Link("wireless", address)));
        }
        if (row.ethernet() != null) {
            row.ethernet().forEach(address -> links.add(new Link("ethernet", address)));
        }
        return links;
    }

    private List<DetailsView.Part> parts(ApiQuickShareLsResponseDTO row, Cycle cycle) {
        List<DetailsView.Part> parts = new ArrayList<>();
        List<Link> links = links(row);
        String left = timeLeft(row, clock);
        Link link = links.isEmpty() ? null : links.get(cycle.index(links.size()));
        if (link == null) {
            parts.add(new DetailsView.Value("Link", row.relative()));
            parts.add(new DetailsView.Note("This machine has no address in a network. Open the path above at an "
                    + "address that reaches it."));
        } else {
            parts.add(new DetailsView.Value("Link %d of %d, %s".formatted(cycle.index(links.size()) + 1,
                    links.size(), link.kind()), link.address()));
            if (link.kind().equals("ethernet")) {
                parts.add(new DetailsView.Note("A device in the wireless network may not reach an ethernet address."));
            }
        }
        parts.add(new DetailsView.Value("Password",
                row.secure() ? row.secret() : "none, the file is not encrypted"));
        parts.add(new DetailsView.Value("Time left", left));
        if (link != null && !left.equals("used") && !left.equals("expired")) {
            parts.add(new DetailsView.Picture(new QrCode(link.address())));
        }
        parts.add(new DetailsView.Value("Path", row.resourcePath()));
        parts.add(new DetailsView.Value("Size", row.size()));
        parts.add(new DetailsView.Value("Id", row.id()));
        parts.add(new DetailsView.Value("Options", options(row)));
        parts.add(new DetailsView.Value("Real path", row.resourceRealPath()));
        parts.add(new DetailsView.Value("Created", Times.exact(row.created())));
        return parts;
    }
}
