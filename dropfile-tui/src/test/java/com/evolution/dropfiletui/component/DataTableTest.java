package com.evolution.dropfiletui.component;

import com.evolution.dropfiletui.app.TestUi;
import dev.tamboui.toolkit.element.Element;
import dev.tamboui.tui.event.KeyCode;
import org.junit.jupiter.api.Test;

import java.util.Comparator;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class DataTableTest {

    private record Item(String id, String name, int size) {
    }

    private static class TableScreen implements Screen {

        private DataTable<Item> table;

        private TableActions<Item> actions;

        private TableScreen create(ScreenStack screens) {
            Column<Item> name = new Column<>("Name", 0, 10, 40, Column.Fit.MIDDLE, Item::name,
                    Comparator.comparing(Item::name));
            Column<Item> size = new Column<>("Size", 1, 6, 6, Column.Fit.END,
                    item -> String.valueOf(item.size()), Comparator.comparingInt(Item::size));
            Column<Item> id = new Column<>("Identifier", 2, 30, 30, Column.Fit.END, Item::id,
                    Comparator.comparing(Item::id));
            table = new DataTable<>(screens.focus(), List.of(name, size, id), Item::id, Item::name,
                    name.order(), Comparator.comparingInt(item -> 0), "Nothing here", true);
            actions = new TableActions<>(table, screens);
            return this;
        }

        @Override
        public String title() {
            return "table";
        }

        @Override
        public Element element(boolean active) {
            return table.element(active);
        }

        @Override
        public String focus() {
            return DataTable.ROWS;
        }

        @Override
        public List<Action> actions() {
            return actions.list(List.of(), List.of());
        }
    }

    private final TableScreen screen = new TableScreen();

    private final List<Item> items = List.of(new Item("1", "bravo", 2), new Item("2", "alpha", 3),
            new Item("3", "charlie", 1));

    private TestUi start(int width) {
        TestUi ui = new TestUi(width, 12, context -> screen.create(context.screens()));
        screen.table.showRows(items);
        ui.draw();
        return ui;
    }

    private String currentName() {
        return screen.table.current().orElseThrow().name();
    }

    @Test
    void columnsThatDoNotFitAreHidden() {
        try (TestUi ui = start(40)) {
            assertThat(ui.screen()).contains("Name", "Size").doesNotContain("Identifier");
            ui.resize(80, 24);
            assertThat(ui.screen()).contains("Identifier");
        }
    }

    @Test
    void cursorAndMarksStayOnTheirRowsWhenRowsChange() {
        try (TestUi ui = start(40)) {
            assertThat(currentName()).isEqualTo("alpha");
            ui.key(KeyCode.DOWN);
            ui.key(' ');
            assertThat(screen.table.selection()).extracting(Item::name).containsExactly("bravo");
            assertThat(currentName()).isEqualTo("charlie");

            screen.table.showRows(List.of(new Item("1", "bravo", 2), new Item("3", "charlie", 1),
                    new Item("4", "aaa", 1)));
            ui.draw();
            assertThat(currentName()).isEqualTo("charlie");
            assertThat(screen.table.markedCount()).isEqualTo(1);
            assertThat(ui.screen()).contains("1 marked  3/3");

            screen.table.showRows(List.of(new Item("3", "charlie", 1)));
            assertThat(screen.table.markedCount()).isZero();
        }
    }

    @Test
    void filterIsTypedKeptAndCleared() {
        try (TestUi ui = start(40)) {
            ui.ctrl('f');
            ui.type("ARL");
            assertThat(ui.screen()).contains("charlie", "1/1 of 3").doesNotContain("alpha");
            ui.key(KeyCode.ENTER);
            assertThat(ui.focused()).isEqualTo(DataTable.ROWS);
            assertThat(ui.screen()).contains("Filter: ARL", "Esc clear filter");
            ui.key(KeyCode.ESCAPE);
            assertThat(ui.screen()).contains("alpha", "bravo", "3/3").doesNotContain("Filter:");
            assertThat(ui.quit()).isFalse();
        }
    }

    @Test
    void sortingByTheSameColumnTwiceTurnsTheOrder() {
        try (TestUi ui = start(40)) {
            screen.table.sortBy(screen.table.columns().get(1));
            ui.draw();
            assertThat(screen.table.rows()).extracting(Item::size).containsExactly(1, 2, 3);
            assertThat(ui.screen()).contains("^ Size");
            screen.table.sortBy(screen.table.columns().get(1));
            ui.draw();
            assertThat(screen.table.rows()).extracting(Item::size).containsExactly(3, 2, 1);
            assertThat(ui.screen()).contains("v Size");
        }
    }

    @Test
    void emptyTableSaysWhyAndHostileNamesAreCleaned() {
        try (TestUi ui = start(40)) {
            screen.table.showRows(List.of());
            ui.draw();
            assertThat(ui.screen()).contains("Nothing here", "0/0");
            screen.table.showRows(List.of(new Item("9", "a\u001B[2J\u202Eb", 1)));
            ui.draw();
            assertThat(ui.screen()).contains("a�[2J�b").doesNotContain("\u001B", "\u202E");
        }
    }
}
