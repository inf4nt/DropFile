package com.evolution.dropfiletui.component;

import com.evolution.dropfiletui.text.DisplayText;
import dev.tamboui.layout.Rect;
import dev.tamboui.layout.Size;
import dev.tamboui.style.Style;
import dev.tamboui.terminal.Frame;
import dev.tamboui.toolkit.Toolkit;
import dev.tamboui.toolkit.element.Element;
import dev.tamboui.toolkit.element.RenderContext;
import dev.tamboui.toolkit.element.StyledElement;
import dev.tamboui.toolkit.event.EventResult;
import dev.tamboui.tui.event.KeyCode;
import dev.tamboui.tui.event.KeyEvent;
import dev.tamboui.widgets.input.TextInputState;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Rows with a header, a status line, a cursor and marks that belong to row ids, a filter and an order. Only
 * the rows that fit on the screen are drawn.
 */
public class DataTable<T> {

    public static final String ROWS = "table";

    public static final String FILTER = "filter";

    private final Focus focus;

    private final List<Column<T>> columns;

    private final Function<T, String> id;

    private final Function<T, String> filterText;

    private final Comparator<T> defaultOrder;

    private final Comparator<T> groupOrder;

    private final String emptyHint;

    private final boolean marks;

    private final TextInputState filter = new TextInputState();

    private final Set<String> marked = new LinkedHashSet<>();

    private final Map<String, String> searchable = new HashMap<>();

    private List<T> all = new ArrayList<>();

    private List<T> visible = new ArrayList<>();

    private Predicate<T> condition = row -> true;

    private Column<T> sortColumn;

    private boolean descending;

    private String cursorId;

    private int cursor;

    private int offset;

    private int page = 1;

    private boolean loaded;

    private String error;

    private String appliedFilter = "";

    private Runnable onTab;

    public DataTable(Focus focus, List<Column<T>> columns, Function<T, String> id, Function<T, String> filterText,
                     Comparator<T> defaultOrder, Comparator<T> groupOrder, String emptyHint, boolean marks) {
        this.focus = focus;
        this.columns = columns;
        this.id = id;
        this.filterText = filterText;
        this.defaultOrder = defaultOrder;
        this.groupOrder = groupOrder;
        this.emptyHint = emptyHint;
        this.marks = marks;
    }

    public void showRows(List<T> rows) {
        loaded = true;
        error = null;
        all = new ArrayList<>(rows);
        searchable.clear();
        Set<String> present = new java.util.HashSet<>();
        for (T row : all) {
            String rowId = id.apply(row);
            present.add(rowId);
            searchable.put(rowId, normalize(filterText.apply(row)));
        }
        marked.retainAll(present);
        sort();
        apply();
    }

    /** Forgets rows, cursor, marks and filter: another folder. */
    public void reset() {
        all = new ArrayList<>();
        visible = new ArrayList<>();
        searchable.clear();
        marked.clear();
        filter.clear();
        appliedFilter = "";
        cursorId = null;
        cursor = 0;
        offset = 0;
        loaded = false;
        error = null;
    }

    public void showLoading() {
        loaded = false;
        error = null;
    }

    public void showError(String message) {
        error = message;
    }

    public List<Column<T>> columns() {
        return columns;
    }

    public void sortBy(Column<T> column) {
        descending = sortColumn == column && !descending;
        sortColumn = column;
        sort();
        apply();
    }

    public int sortIndex() {
        return sortColumn == null ? 0 : columns.indexOf(sortColumn);
    }

    public void showOnly(Predicate<T> condition) {
        this.condition = condition;
        apply();
    }

    private void sort() {
        Comparator<T> order = sortColumn == null ? defaultOrder : sortColumn.order();
        if (sortColumn != null && descending) {
            order = order.reversed();
        }
        all.sort(groupOrder.thenComparing(order).thenComparing(id));
    }

    private void apply() {
        String needle = normalize(filter.text());
        appliedFilter = filter.text();
        List<T> result = new ArrayList<>();
        for (T row : all) {
            if (condition.test(row) && (needle.isEmpty() || searchable.get(id.apply(row)).contains(needle))) {
                result.add(row);
            }
        }
        visible = result;
        int index = -1;
        for (int i = 0; i < visible.size(); i++) {
            if (id.apply(visible.get(i)).equals(cursorId)) {
                index = i;
                break;
            }
        }
        if (index >= 0) {
            cursor = index;
        } else {
            cursor = Math.max(0, Math.min(cursor, visible.size() - 1));
            if (!visible.isEmpty()) {
                cursorId = id.apply(visible.get(cursor));
            }
        }
    }

    private String normalize(String value) {
        return Normalizer.normalize(value == null ? "" : value, Normalizer.Form.NFC).toLowerCase(java.util.Locale.ROOT);
    }

    private void applyTypedFilter() {
        PastedText.clean(filter);
        if (!filter.text().equals(appliedFilter)) {
            apply();
        }
    }

    public Optional<T> current() {
        applyTypedFilter();
        return cursor < visible.size() ? Optional.of(visible.get(cursor)) : Optional.empty();
    }

    public Optional<T> row(String rowId) {
        return all.stream().filter(row -> id.apply(row).equals(rowId)).findFirst();
    }

    public String id(T row) {
        return id.apply(row);
    }

    public List<T> rows() {
        return Collections.unmodifiableList(all);
    }

    public List<T> selection() {
        if (!marked.isEmpty()) {
            return all.stream().filter(row -> marked.contains(id.apply(row))).toList();
        }
        return current().map(List::of).orElse(List.of());
    }

    public int markedCount() {
        return marked.size();
    }

    public int visibleCount() {
        applyTypedFilter();
        return visible.size();
    }

    public int hiddenSelectionCount() {
        applyTypedFilter();
        Set<String> shown = new java.util.HashSet<>();
        visible.forEach(row -> shown.add(id.apply(row)));
        return (int) marked.stream().filter(rowId -> !shown.contains(rowId)).count();
    }

    public void clearMarks() {
        marked.clear();
    }

    public void moveTo(String rowId) {
        applyTypedFilter();
        for (int i = 0; i < visible.size(); i++) {
            if (id.apply(visible.get(i)).equals(rowId)) {
                cursor = i;
                cursorId = rowId;
                return;
            }
        }
    }

    private void move(int delta) {
        applyTypedFilter();
        if (visible.isEmpty()) {
            return;
        }
        cursor = (int) Math.max(0, Math.min((long) cursor + delta, visible.size() - 1));
        cursorId = id.apply(visible.get(cursor));
    }

    public boolean marks() {
        return marks;
    }

    public void openFilter() {
        filter.moveCursorToEnd();
        focus.moveTo(FILTER);
    }

    public void closeFilter() {
        applyTypedFilter();
        focus.moveTo(ROWS);
    }

    public void clearFilter() {
        filter.clear();
        apply();
        focus.moveTo(ROWS);
    }

    public boolean filterFocused() {
        return focus.isOn(FILTER);
    }

    public boolean filtered() {
        return !filter.text().isEmpty();
    }

    public void toggleMark() {
        current().ifPresent(row -> {
            String rowId = id.apply(row);
            if (!marked.remove(rowId)) {
                marked.add(rowId);
            }
            move(1);
        });
    }

    public void toggleVisibleMarks() {
        applyTypedFilter();
        List<String> ids = visible.stream().map(id).toList();
        if (marked.containsAll(ids)) {
            ids.forEach(marked::remove);
        } else {
            marked.addAll(ids);
        }
    }

    /** Runs on Tab while the rows have the focus: Tab never reaches the global handler. */
    public void onTab(Runnable action) {
        this.onTab = action;
    }

    private EventResult handleMovement(KeyEvent key) {
        if (key.hasCtrl() || key.hasAlt()) {
            return EventResult.UNHANDLED;
        }
        switch (key.code()) {
            case UP -> move(-1);
            case DOWN -> move(1);
            case PAGE_UP -> move(-page);
            case PAGE_DOWN -> move(page);
            case HOME -> move(Integer.MIN_VALUE / 2);
            case END -> move(Integer.MAX_VALUE / 2);
            default -> {
                if (key.code() == KeyCode.TAB && onTab != null && !key.hasShift()) {
                    onTab.run();
                    return EventResult.HANDLED;
                }
                return EventResult.UNHANDLED;
            }
        }
        return EventResult.HANDLED;
    }

    /** The rows and, in the last line, filter and position. */
    public Sized element(boolean active) {
        return new Sized(size -> content(active, size));
    }

    private Element content(boolean active, Size size) {
        applyTypedFilter();
        RowsElement rows = new RowsElement();
        if (active) {
            rows.id(ROWS).focusable().onKeyEvent(this::handleMovement);
        }
        return Toolkit.column(rows.fill(), statusLine(active, size.width()).length(1));
    }

    private StyledElement<?> statusLine(boolean active, int width) {
        String position = "%d/%d".formatted(visible.isEmpty() ? 0 : cursor + 1, visible.size());
        long total = all.stream().filter(condition).count();
        if (visible.size() != total) {
            position += " of " + total;
        }
        if (!marked.isEmpty()) {
            position = marked.size() + " marked  " + position;
        }
        boolean typing = active && focus.isOn(FILTER);
        Element left;
        if (typing) {
            left = Toolkit.row(
                    Toolkit.text("Filter: ").length(8),
                    Toolkit.textInput(filter).id(FILTER)
                            .onKeyEvent(this::handleFilterKey)
                            .fill());
        } else if (filtered()) {
            int room = Math.max(0, width - DisplayText.width(position) - 9);
            left = Toolkit.text("Filter: " + DisplayText.fitEnd(DisplayText.clean(filter.text()), room));
        } else {
            left = Toolkit.text("");
        }
        return Toolkit.row(
                ((StyledElement<?>) left).fill(),
                Toolkit.text(" " + position).length(DisplayText.width(position) + 1));
    }

    private EventResult handleFilterKey(KeyEvent key) {
        return switch (key.code()) {
            case UP, DOWN, PAGE_UP, PAGE_DOWN -> handleMovement(key);
            default -> EventResult.UNHANDLED;
        };
    }

    /** Widths of the columns that are shown; -1 for a hidden one. */
    private int[] widths(int width) {
        int available = width - (marks ? 2 : 0);
        int[] widths = new int[columns.size()];
        for (int i = 0; i < widths.length; i++) {
            widths[i] = columns.get(i).minWidth();
        }
        while (needed(widths) > available) {
            int hide = -1;
            for (int i = 0; i < widths.length; i++) {
                if (widths[i] >= 0 && columns.get(i).priority() > 0
                        && (hide < 0 || columns.get(i).priority() > columns.get(hide).priority())) {
                    hide = i;
                }
            }
            if (hide < 0) {
                break;
            }
            widths[hide] = -1;
        }
        int left = available - needed(widths);
        int[] order = java.util.stream.IntStream.range(0, widths.length)
                .boxed()
                .sorted(Comparator.comparingInt(i -> columns.get(i).priority()))
                .mapToInt(Integer::intValue)
                .toArray();
        for (int i : order) {
            if (widths[i] < 0 || left <= 0) {
                continue;
            }
            int add = Math.min(left, columns.get(i).maxWidth() - widths[i]);
            widths[i] += add;
            left -= add;
        }
        if (order.length > 0 && left != 0) {
            // what remains, or what is missing, goes to the first column that is always shown
            widths[order[0]] = Math.max(1, widths[order[0]] + left);
        }
        return widths;
    }

    private int needed(int[] widths) {
        int[] shown = Arrays.stream(widths).filter(w -> w >= 0).toArray();
        return Arrays.stream(shown).sum() + Math.max(0, shown.length - 1);
    }

    private String line(String mark, int[] widths, Function<Column<T>, String> cell) {
        StringBuilder line = new StringBuilder();
        if (marks) {
            line.append(mark).append(' ');
        }
        boolean first = true;
        for (int i = 0; i < widths.length; i++) {
            if (widths[i] < 0) {
                continue;
            }
            if (!first) {
                line.append(' ');
            }
            first = false;
            Column<T> column = columns.get(i);
            String text = cell.apply(column);
            text = column.fit() == Column.Fit.MIDDLE
                    ? DisplayText.fitMiddle(text, widths[i])
                    : DisplayText.fitEnd(text, widths[i]);
            line.append(text).append(" ".repeat(Math.max(0, widths[i] - DisplayText.width(text))));
        }
        return line.toString();
    }

    private class RowsElement extends StyledElement<RowsElement> {

        @Override
        public dev.tamboui.toolkit.element.Size preferredSize(int availableWidth, int availableHeight,
                                                              RenderContext context) {
            int rows = visible.isEmpty() ? 2 : visible.size() + 1;
            return dev.tamboui.toolkit.element.Size.of(Math.max(0, availableWidth), rows);
        }

        @Override
        protected void renderContent(Frame frame, Rect area, RenderContext context) {
            Style base = context.currentStyle();
            String placeholder = placeholder();
            if (placeholder != null) {
                List<String> lines = DisplayText.wrapWords(placeholder, area.width());
                for (int i = 0; i < lines.size() && i < area.height(); i++) {
                    frame.buffer().setString(area.x(), area.y() + i, lines.get(i), base);
                }
                return;
            }
            int[] widths = widths(area.width());
            String header = line(" ", widths, column -> column == sortColumn
                    ? (descending ? "v " : "^ ") + column.title()
                    : column.title());
            frame.buffer().setString(area.x(), area.y(), header, base.bold());
            page = Math.max(1, area.height() - 1);
            if (cursor < offset) {
                offset = cursor;
            }
            if (cursor >= offset + page) {
                offset = cursor - page + 1;
            }
            offset = Math.max(0, Math.min(offset, visible.size() - page));
            for (int i = 0; i < page && offset + i < visible.size(); i++) {
                T row = visible.get(offset + i);
                String text = line(marked.contains(id.apply(row)) ? "*" : " ", widths,
                        column -> DisplayText.clean(column.text().apply(row)));
                Style style = base;
                if (offset + i == cursor) {
                    style = base.reversed();
                    text += " ".repeat(Math.max(0, area.width() - DisplayText.width(text)));
                }
                frame.buffer().setString(area.x(), area.y() + 1 + i, text, style);
            }
        }

        private String placeholder() {
            if (!visible.isEmpty()) {
                return null;
            }
            if (error != null && all.isEmpty()) {
                return "Error: " + DisplayText.clean(error);
            }
            if (!loaded) {
                return "Loading...";
            }
            return all.isEmpty() ? emptyHint : "Nothing matches the filter";
        }
    }
}
