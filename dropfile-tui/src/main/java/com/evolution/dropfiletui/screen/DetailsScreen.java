package com.evolution.dropfiletui.screen;

import com.evolution.dropfiletui.app.UiContext;
import com.evolution.dropfiletui.component.Action;
import com.evolution.dropfiletui.component.DetailsView;
import com.evolution.dropfiletui.component.Screen;
import com.evolution.dropfiletui.component.Shortcut;
import dev.tamboui.toolkit.element.Element;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.Supplier;

/** Full values of one row. It passes ticks to the table below, so the values stay fresh. */
public class DetailsScreen<T> implements Screen {

    private final UiContext ui;

    private final String title;

    private final TableScreen<T> table;

    private final String id;

    private final Function<T, List<DetailsView.Part>> parts;

    private final Supplier<List<Action>> actions;

    private final DetailsView view;

    private T row;

    /** A row that was just made does not count as gone before a load has brought it once. */
    private boolean seen;

    public DetailsScreen(UiContext ui, String title, TableScreen<T> table, String id, T row,
                         Function<T, List<DetailsView.Part>> parts, Supplier<List<Action>> actions) {
        this.ui = ui;
        this.title = title;
        this.table = table;
        this.id = id;
        this.row = row;
        this.parts = parts;
        this.actions = actions;
        this.view = new DetailsView(actions);
    }

    @Override
    public String title() {
        return title;
    }

    @Override
    public String focus() {
        return DetailsView.TEXT;
    }

    @Override
    public void tick(Instant now) {
        table.tick(now);
    }

    @Override
    public String status() {
        boolean gone = seen && table.row(id).isEmpty();
        return gone ? "No longer in the list" : table.status();
    }

    @Override
    public Element element(boolean active) {
        table.row(id).ifPresent(current -> {
            row = current;
            seen = true;
        });
        view.show(parts.apply(row));
        return view.element(active);
    }

    @Override
    public List<Action> actions() {
        List<Action> result = new ArrayList<>(actions.get());
        result.add(new Action(Shortcut.BACK, "back", true, () -> ui.screens().close(this)));
        return result;
    }
}
