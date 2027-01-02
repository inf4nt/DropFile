package com.evolution.dropfiletui.file;

import com.evolution.dropfile.common.CommonUtils;
import com.evolution.dropfiletui.app.BackgroundTasks;
import com.evolution.dropfiletui.app.UiContext;
import com.evolution.dropfiletui.component.Action;
import com.evolution.dropfiletui.component.Column;
import com.evolution.dropfiletui.component.DataTable;
import com.evolution.dropfiletui.component.PastedText;
import com.evolution.dropfiletui.component.Screen;
import com.evolution.dropfiletui.component.Shortcut;
import com.evolution.dropfiletui.component.Sized;
import com.evolution.dropfiletui.component.TableActions;
import com.evolution.dropfiletui.text.DisplayText;
import com.evolution.dropfiletui.text.Times;
import dev.tamboui.layout.Size;
import dev.tamboui.toolkit.Toolkit;
import dev.tamboui.toolkit.element.Element;
import dev.tamboui.toolkit.element.StyledElement;
import dev.tamboui.toolkit.event.EventResult;
import dev.tamboui.tui.event.KeyCode;
import dev.tamboui.tui.event.KeyEvent;
import dev.tamboui.widgets.input.TextInputState;

import java.io.File;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.NoSuchFileException;
import java.nio.file.NotDirectoryException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;

/** A screen that chooses one file or folder of this machine. */
public class FilePicker implements Screen {

    public enum Mode {
        FILE, FILE_OR_DIRECTORY
    }

    private static final String PATH = "path";

    private static final String DRIVES = "Drives";

    private static final String STORAGE_HINT = "Run termux-setup-storage to see the files of the phone";

    private final String title;

    private final Mode mode;

    private final LocalFiles files;

    private final UiContext ui;

    private final Consumer<Path> onChosen;

    private final DataTable<FileEntry> table;

    private final TableActions<FileEntry> tableActions;

    private TextInputState pathField = new TextInputState();

    private Path folder;

    private boolean drives;

    /** False while only the reason of a failure is shown. */
    private boolean listed;

    private boolean showHidden;

    private BackgroundTasks.Task loading;

    private int read;

    /** onChosen runs after the picker has closed itself; cancelling calls nothing. */
    public FilePicker(String title, Mode mode, LocalFiles files, UiContext ui, Consumer<Path> onChosen) {
        this.title = title;
        this.mode = mode;
        this.files = files;
        this.ui = ui;
        this.onChosen = onChosen;
        Column<FileEntry> name = new Column<>("Name", 0, 20, Integer.MAX_VALUE / 2, Column.Fit.MIDDLE,
                this::nameText, Comparator.comparing(FileEntry::name, String.CASE_INSENSITIVE_ORDER));
        Column<FileEntry> size = new Column<>("Size", 1, 9, 9, Column.Fit.END,
                entry -> entry.kind() == FileEntry.Kind.FILE ? CommonUtils.toDisplaySize(entry.size()) : "",
                Comparator.comparingLong(FileEntry::size));
        Column<FileEntry> modified = new Column<>("Modified", 2, 16, 16, Column.Fit.END,
                entry -> Times.minutes(entry.modified()),
                Comparator.comparing(FileEntry::modified, Comparator.nullsFirst(Comparator.naturalOrder())));
        this.table = new DataTable<>(ui.screens().focus(), List.of(name, size, modified),
                FileEntry::name, FileEntry::name, name.order(),
                Comparator.comparingInt(entry -> entry.kind() == FileEntry.Kind.DIRECTORY ? 0 : 1),
                "The folder is empty", false);
        this.tableActions = new TableActions<>(table, ui.screens());
        table.onTab(this::openPathField);
        table.showOnly(this::shown);
    }

    private boolean shown(FileEntry entry) {
        return showHidden || !entry.hidden();
    }

    private String nameText(FileEntry entry) {
        return switch (entry.kind()) {
            case DIRECTORY -> drives ? entry.name() : entry.name() + "/";
            case FILE -> entry.name();
            case BROKEN_LINK -> entry.name() + " (broken link)";
            case NOT_READABLE -> entry.name() + " (no access)";
            case OTHER -> entry.name() + " (not a file)";
        };
    }

    @Override
    public String title() {
        return title;
    }

    @Override
    public String focus() {
        return DataTable.ROWS;
    }

    @Override
    public void opened() {
        open(null, null);
        ui.tasks().run(files::storageMissing, missing -> {
            if (missing) {
                ui.messages().show(STORAGE_HINT);
            }
        }, failure -> {
        });
    }

    @Override
    public void closed() {
        stopLoading();
    }

    @Override
    public String status() {
        return loading == null ? "" : "Reading... %d  Esc stops".formatted(read);
    }

    @Override
    public Element element(boolean active) {
        return new Sized(size -> content(active, size));
    }

    private Element content(boolean active, Size size) {
        StyledElement<?> pathLine;
        if (active && ui.screens().focus().isOn(PATH)) {
            PastedText.clean(pathField);
            pathLine = Toolkit.textInput(pathField).id(PATH).onKeyEvent(this::handlePathKey);
        } else {
            String shown = drives ? DRIVES : folder == null ? "" : DisplayText.clean(folder.toString());
            pathLine = Toolkit.text(DisplayText.fitStart(shown, size.width()));
        }
        return Toolkit.column(pathLine.length(1), table.element(active).fill());
    }

    @Override
    public List<Action> actions() {
        if (ui.screens().focus().isOn(PATH)) {
            return List.of(
                    new Action(Shortcut.OPEN, "go", true, this::go),
                    Action.hint(Shortcut.NEXT, "complete"),
                    new Action(Shortcut.BACK, "cancel", true, this::closePathField));
        }
        FileEntry current = table.current().orElse(null);
        boolean directory = current != null && current.kind() == FileEntry.Kind.DIRECTORY;
        Action open = new Action(Shortcut.OPEN, directory ? "open" : "choose", current != null, this::openOrChoose);
        Action choose = new Action(Shortcut.SELECT, "choose", current != null, this::chooseCurrent);
        List<Action> before = new ArrayList<>();
        // what Enter does not do anyway comes first: a narrow screen has room for one hint
        if (directory && mode == Mode.FILE_OR_DIRECTORY && !drives) {
            before.add(choose);
            before.add(open);
        } else {
            before.add(open);
            before.add(choose);
        }
        before.add(new Action(Shortcut.PARENT, "up", parentAvailable(), this::up));
        List<Action> after = new ArrayList<>();
        after.add(new Action(Shortcut.HIDDEN_FILES, "hidden files", true, this::toggleHidden));
        after.add(new Action(Shortcut.REFRESH, "reload", !drives, () -> open(folder, currentName())));
        after.add(Action.hint(Shortcut.NEXT, "path"));
        if (loading != null && listed) {
            after.add(new Action(Shortcut.BACK, "stop", true, this::stopLoading));
        } else {
            after.add(new Action(Shortcut.BACK, "cancel", true, () -> ui.screens().close(this)));
        }
        return tableActions.list(before, after);
    }

    private boolean parentAvailable() {
        if (drives || folder == null) {
            return false;
        }
        // Windows: above the root of a drive is the list of drives
        return folder.getParent() != null || File.separatorChar == '\\';
    }

    private String currentName() {
        return table.current().map(FileEntry::name).orElse(null);
    }

    private void openOrChoose() {
        FileEntry current = table.current().orElse(null);
        if (current == null) {
            return;
        }
        if (current.kind() == FileEntry.Kind.DIRECTORY) {
            open(current.path(), null);
        } else {
            choose(current);
        }
    }

    private void chooseCurrent() {
        table.current().ifPresent(this::choose);
    }

    private void choose(FileEntry entry) {
        if (entry.kind() == FileEntry.Kind.DIRECTORY) {
            if (mode == Mode.FILE || drives) {
                ui.messages().show("Only a file can be chosen here");
                return;
            }
        } else if (entry.kind() != FileEntry.Kind.FILE) {
            ui.messages().show("Cannot choose " + DisplayText.clean(nameText(entry)));
            return;
        }
        ui.screens().close(this);
        onChosen.accept(entry.path().toAbsolutePath());
    }

    private void up() {
        Path parent = folder.getParent();
        if (parent != null) {
            open(parent, String.valueOf(folder.getFileName()));
        } else {
            showDrives(folder.toString());
        }
    }

    private void showDrives(String cursor) {
        stopLoading();
        loading = ui.tasks().run(files::drives, roots -> {
            loading = null;
            drives = true;
            listed = true;
            table.reset();
            table.showRows(roots);
            table.moveTo(cursor);
        }, failure -> {
            loading = null;
            ui.messages().show(DisplayText.clean(reason(DRIVES, failure)));
        });
    }

    private void toggleHidden() {
        showHidden = !showHidden;
        table.showOnly(this::shown);
        ui.messages().show(showHidden ? "Hidden files are shown" : "Hidden files are not shown");
    }

    private record Listing(Path folder, List<FileEntry> entries, Exception failure, String cursor) {
    }

    /**
     * @param target null for the folder to start in
     * @param cursor the name to put the cursor on, or null
     */
    private void open(Path target, String cursor) {
        stopLoading();
        read = 0;
        loading = ui.tasks().run(() -> {
            Path path = target == null ? files.start() : target;
            try {
                List<FileEntry> entries = files.read(path, count -> ui.tasks().onUiThread(() -> read = count));
                return new Listing(path, entries, null, cursor);
            } catch (Exception e) {
                return new Listing(path, null, e, cursor);
            }
        }, this::show, failure -> {
            loading = null;
            ui.messages().show(DisplayText.clean(reason(String.valueOf(target), failure)));
        });
    }

    private void show(Listing listing) {
        loading = null;
        if (listing.failure() != null) {
            String message = reason(String.valueOf(listing.folder()), listing.failure());
            if (listed) {
                ui.messages().show(DisplayText.clean(message));
            } else {
                folder = listing.folder();
                table.showError(message);
            }
            return;
        }
        boolean sameFolder = listed && !drives && listing.folder().equals(folder);
        folder = listing.folder();
        drives = false;
        listed = true;
        files.remember(folder);
        if (!sameFolder) {
            table.reset();
        }
        String cursor = listing.cursor();
        if (cursor != null && listing.entries().stream().anyMatch(e -> e.hidden() && e.name().equals(cursor))) {
            showHidden = true;
        }
        table.showRows(listing.entries());
        if (cursor != null) {
            table.moveTo(cursor);
        }
    }

    private void stopLoading() {
        if (loading != null) {
            loading.cancel();
            loading = null;
        }
    }

    private String reason(String path, Throwable failure) {
        return switch (failure) {
            case AccessDeniedException _ -> "No permission to open " + path;
            case NoSuchFileException _ -> "Does not exist: " + path;
            case NotDirectoryException _ -> "Not a folder: " + path;
            default -> "Cannot open " + path + ": " + failure.getMessage();
        };
    }

    private void openPathField() {
        String text = drives || folder == null ? "" : folder.toString();
        if (!text.isEmpty() && !text.endsWith(File.separator)) {
            text += File.separator;
        }
        pathField = new TextInputState();
        pathField.setText(text);
        pathField.moveCursorToEnd();
        ui.screens().focus().moveTo(PATH);
    }

    private void closePathField() {
        ui.screens().focus().moveTo(DataTable.ROWS);
    }

    private EventResult handlePathKey(KeyEvent key) {
        if (key.code() == KeyCode.TAB && !key.hasShift()) {
            complete();
            return EventResult.HANDLED;
        }
        return EventResult.UNHANDLED;
    }

    private record Target(Path folder, String cursor) {
    }

    private void go() {
        PastedText.clean(pathField);
        String typed = pathField.text().strip();
        if (typed.isEmpty()) {
            closePathField();
            return;
        }
        Path target;
        try {
            target = files.resolve(typed, folder);
        } catch (InvalidPathException e) {
            ui.messages().show("Not a valid path: " + DisplayText.clean(typed));
            return;
        }
        closePathField();
        ui.tasks().run(() -> {
            if (Files.isRegularFile(target) && target.getParent() != null) {
                return new Target(target.getParent(), String.valueOf(target.getFileName()));
            }
            return new Target(target, null);
        }, found -> open(found.folder(), found.cursor()),
                failure -> ui.messages().show(DisplayText.clean(reason(String.valueOf(target), failure))));
    }

    private void complete() {
        PastedText.clean(pathField);
        String typed = pathField.text();
        TextInputState field = pathField;
        ui.tasks().run(() -> files.complete(typed, folder), completion -> {
            if (field != pathField || !field.text().equals(typed)) {
                return;
            }
            field.setText(completion.text());
            field.moveCursorToEnd();
            if (completion.matches() != 1) {
                ui.messages().show(completion.matches() + " matches");
            }
        }, failure -> ui.messages().show(DisplayText.clean(reason(typed, failure))));
    }
}
