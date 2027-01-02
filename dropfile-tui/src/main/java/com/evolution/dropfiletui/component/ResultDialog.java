package com.evolution.dropfiletui.component;

import com.evolution.dropfiletui.text.DisplayText;
import dev.tamboui.layout.Size;
import dev.tamboui.toolkit.Toolkit;

import java.util.Comparator;
import java.util.List;

/** What an operation did to each of several rows. */
public class ResultDialog extends Dialog {

    /** @param failure null unless the row failed with a reason */
    public record Line(String id, String name, String result, boolean failed, Throwable failure) {
    }

    private final ScreenStack screens;

    private final String what;

    private final String summary;

    private final DataTable<Line> table;

    private final int rows;

    public ResultDialog(ScreenStack screens, String title, List<Line> lines) {
        super(title);
        this.screens = screens;
        this.what = title;
        this.rows = lines.size();
        long failed = lines.stream().filter(Line::failed).count();
        this.summary = (lines.size() - failed) + " done" + (failed == 0 ? "" : ", " + failed + " failed");
        Column<Line> name = new Column<>("Name", 0, 10, Integer.MAX_VALUE / 2, Column.Fit.MIDDLE,
                Line::name, Comparator.comparing(Line::name, String.CASE_INSENSITIVE_ORDER));
        Column<Line> result = new Column<>("Result", 0, 12, 12, Column.Fit.END,
                Line::result, Comparator.comparing(Line::result));
        this.table = new DataTable<>(screens.focus(), List.of(name, result), Line::id, Line::name, name.order(),
                Comparator.comparingInt(line -> line.failed() ? 0 : 1), "Nothing was done", false);
        table.showRows(lines);
    }

    @Override
    protected dev.tamboui.toolkit.elements.Column content(Size size) {
        // the rows, their header and the position
        int height = Math.max(3, Math.min(rows + 2, size.height() - 1));
        return Toolkit.column(
                Toolkit.text(DisplayText.fitEnd(summary, size.width())).length(1),
                table.element(true).rows(height).length(height));
    }

    @Override
    public String focus() {
        return DataTable.ROWS;
    }

    @Override
    public List<Action> actions() {
        Line current = table.current().orElse(null);
        Action close = new Action(Shortcut.BACK, "close", true, () -> screens.close(this));
        if (current == null || current.failure() == null) {
            return List.of(close);
        }
        return List.of(new Action(Shortcut.OPEN, "reason", true, () -> screens.push(new ErrorDialog(screens,
                what + " " + current.name(), String.valueOf(current.failure().getMessage()), current.failure()))),
                close);
    }
}
