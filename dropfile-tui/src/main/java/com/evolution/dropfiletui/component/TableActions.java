package com.evolution.dropfiletui.component;

import java.util.ArrayList;
import java.util.List;

/** The actions that every table has: mark, mark all, filter, sort, and Esc for an applied filter. */
public class TableActions<T> {

    private final DataTable<T> table;

    private final ScreenStack screens;

    public TableActions(DataTable<T> table, ScreenStack screens) {
        this.table = table;
        this.screens = screens;
    }

    /**
     * The actions of the screen around those of the table. While the filter field has the focus, Enter keeps
     * the filter, Esc clears it, and of the others only those with Ctrl stay.
     */
    public List<Action> list(List<Action> before, List<Action> after) {
        List<Action> result = new ArrayList<>();
        if (table.filterFocused()) {
            result.add(new Action(Shortcut.OPEN, "keep filter", true, table::closeFilter));
            before.stream().filter(action -> action.shortcut().whileTyping()).forEach(result::add);
            after.stream().filter(action -> action.shortcut().whileTyping()).forEach(result::add);
            result.add(new Action(Shortcut.BACK, "clear filter", true, table::clearFilter));
            return result;
        }
        result.addAll(before);
        boolean rows = table.visibleCount() > 0;
        if (table.marks()) {
            result.add(new Action(Shortcut.SELECT, "mark", rows, table::toggleMark));
            result.add(new Action(Shortcut.SELECT_VISIBLE, "mark all", rows, table::toggleVisibleMarks));
        }
        result.add(new Action(Shortcut.FILTER, "filter", true, table::openFilter));
        result.add(new Action(Shortcut.SORT, "sort", true, this::chooseOrder));
        result.addAll(after);
        if (table.filtered()) {
            result.removeIf(action -> action.shortcut() == Shortcut.BACK);
            result.add(new Action(Shortcut.BACK, "clear filter", true, table::clearFilter));
        }
        return result;
    }

    private void chooseOrder() {
        List<String> titles = table.columns().stream().map(Column::title).toList();
        screens.push(new ChoiceDialog(screens, "Sort by", List.of(), titles, table.sortIndex(),
                index -> table.sortBy(table.columns().get(index))));
    }
}
