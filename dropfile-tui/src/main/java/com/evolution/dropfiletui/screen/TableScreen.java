package com.evolution.dropfiletui.screen;

import com.evolution.dropfile.common.dto.ApiBatchOperationResult;
import com.evolution.dropfiletui.app.UiContext;
import com.evolution.dropfiletui.component.Action;
import com.evolution.dropfiletui.component.ConfirmDialog;
import com.evolution.dropfiletui.component.DataTable;
import com.evolution.dropfiletui.component.ErrorDialog;
import com.evolution.dropfiletui.component.ResultDialog;
import com.evolution.dropfiletui.component.Shortcut;
import com.evolution.dropfiletui.component.TableActions;
import com.evolution.dropfiletui.daemon.DaemonException;
import dev.tamboui.toolkit.element.Element;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.function.Function;

/** A section that is a table, and the ways to do something to its rows. */
public abstract class TableScreen<T> extends LiveScreen<List<T>> {

    protected interface BatchCall {
        ApiBatchOperationResult execute(Collection<String> ids) throws DaemonException;
    }

    protected interface RowCall {
        void execute(String id) throws DaemonException;
    }

    private final Failures failures;

    private final DataTable<T> table;

    private final TableActions<T> tableActions;

    private final Function<T, String> name;

    /** @param name what a person calls the row, for dialogs and results */
    protected TableScreen(String title, UiContext ui, Failures failures, Duration period, Callable<List<T>> load,
                          DataTable<T> table, Function<T, String> name) {
        super(title, ui, failures, period, load);
        this.failures = failures;
        this.table = table;
        this.tableActions = new TableActions<>(table, ui.screens());
        this.name = name;
    }

    protected abstract List<Action> sectionActions();

    protected DataTable<T> table() {
        return table;
    }

    public Optional<T> row(String id) {
        return table.row(id);
    }

    @Override
    protected void show(List<T> rows) {
        table.showRows(rows);
    }

    @Override
    protected void showError(String message) {
        table.showError(message);
    }

    @Override
    public String focus() {
        return DataTable.ROWS;
    }

    @Override
    public Element element(boolean active) {
        return table.element(active);
    }

    @Override
    public List<Action> actions() {
        return tableActions.list(sectionActions(),
                List.of(new Action(Shortcut.REFRESH, "refresh", true, this::refreshNow)));
    }

    /** One call for all chosen rows. The result of a row is done if its id was found. */
    protected void confirmBatch(String what, String question, String done, BatchCall call) {
        Map<String, String> names = names(table.selection());
        if (names.isEmpty()) {
            return;
        }
        confirm(what, question, names, table.hiddenSelectionCount(), () -> {
            table.clearMarks();
            run(what, () -> call.execute(names.keySet()), result -> reportBatch(what, done, names, result));
        });
    }

    /** One call per chosen row. */
    protected void confirmEach(String what, String question, String done, RowCall call) {
        Map<String, String> names = names(table.selection());
        if (names.isEmpty()) {
            return;
        }
        confirm(what, question, names, table.hiddenSelectionCount(), () -> {
            table.clearMarks();
            runEach(what, done, names, call);
        });
    }

    /** Everything, whatever is marked. */
    protected void confirmAll(String what, String question, String done, VoidCall call) {
        Map<String, String> names = names(table.rows());
        if (names.isEmpty()) {
            return;
        }
        int hidden = names.size() - table.visibleCount();
        confirm(what, question, names, hidden, () -> {
            table.clearMarks();
            execute(what, done, call);
        });
    }

    private void confirm(String what, String question, Map<String, String> names, int hidden, Runnable onYes) {
        ui().screens().push(new ConfirmDialog(ui().screens(), what, question, List.copyOf(names.values()), hidden,
                onYes));
    }

    /** No question. A row that fails does not stop the others; a daemon that is gone does. */
    protected void runEach(String what, String done, Map<String, String> names, RowCall call) {
        run(what, () -> {
            List<ResultDialog.Line> lines = new ArrayList<>();
            for (Map.Entry<String, String> row : names.entrySet()) {
                try {
                    call.execute(row.getKey());
                    lines.add(new ResultDialog.Line(row.getKey(), row.getValue(), done, false, null));
                } catch (DaemonException e) {
                    if (failures.isUnavailable(e)) {
                        throw e;
                    }
                    lines.add(new ResultDialog.Line(row.getKey(), row.getValue(), "failed", true, e));
                }
            }
            return lines;
        }, lines -> report(what, lines));
    }

    private void reportBatch(String what, String done, Map<String, String> names, ApiBatchOperationResult result) {
        List<ResultDialog.Line> lines = new ArrayList<>();
        names.forEach((id, rowName) -> {
            boolean found = result.found() != null && result.found().containsKey(id);
            String text = found ? done
                    : result.ambiguous() != null && result.ambiguous().containsKey(id) ? "ambiguous" : "not found";
            lines.add(new ResultDialog.Line(id, rowName, text, !found, null));
        });
        report(what, lines);
    }

    private void report(String what, List<ResultDialog.Line> lines) {
        if (lines.size() == 1) {
            ResultDialog.Line line = lines.getFirst();
            if (!line.failed()) {
                ui().messages().show(what + ": " + line.name() + " " + line.result());
                return;
            }
            if (line.failure() != null) {
                ui().screens().push(new ErrorDialog(ui().screens(), what + " " + line.name(),
                        failures.text(line.failure()), line.failure()));
                return;
            }
        }
        ui().screens().push(new ResultDialog(ui().screens(), what, lines));
    }

    /** id to name, in the order of the table. */
    protected Map<String, String> names(List<T> rows) {
        Map<String, String> names = new LinkedHashMap<>();
        rows.forEach(row -> names.put(table.id(row), name.apply(row)));
        return names;
    }
}
