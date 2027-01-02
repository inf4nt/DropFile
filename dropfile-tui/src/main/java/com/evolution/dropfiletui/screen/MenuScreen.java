package com.evolution.dropfiletui.screen;

import com.evolution.dropfile.client.DaemonProbe;
import com.evolution.dropfile.client.DaemonState;
import com.evolution.dropfile.client.DaemonStatus;
import com.evolution.dropfiletui.app.AutoRefresh;
import com.evolution.dropfiletui.app.UiContext;
import com.evolution.dropfiletui.component.Action;
import com.evolution.dropfiletui.component.Screen;
import com.evolution.dropfiletui.component.Shortcut;
import com.evolution.dropfiletui.component.Sized;
import dev.tamboui.style.Style;
import dev.tamboui.toolkit.Toolkit;
import dev.tamboui.toolkit.element.Element;
import dev.tamboui.toolkit.elements.ListElement;
import dev.tamboui.widgets.common.ScrollBarPolicy;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.function.Supplier;

/** The first screen: the sections. */
public class MenuScreen implements Screen {

    /** The supplier creates the section each time it is opened, so it starts without marks and filter. */
    public record Entry(String name, String description, Supplier<Screen> screen) {
    }

    private static final String MENU = "menu";

    private static final int NAME_WIDTH = 25;

    /** Narrower than this, only the names are shown. */
    private static final int DESCRIPTIONS_FROM = 50;

    private final UiContext ui;

    private final List<Entry> entries;

    private final Failures failures;

    private final AutoRefresh<DaemonStatus> checks;

    private final ListElement<?> list;

    private DaemonStatus status;

    private boolean descriptions;

    private boolean filled;

    public MenuScreen(UiContext ui, DaemonProbe probe, List<Entry> entries, Failures failures) {
        this.ui = ui;
        this.entries = entries;
        this.failures = failures;
        this.checks = new AutoRefresh<>(ui.tasks(), Duration.ofSeconds(2), probe::check, this::checked,
                failure -> checked(new DaemonStatus(DaemonState.NO_ANSWER, String.valueOf(failure.getMessage()))));
        this.list = Toolkit.list()
                .id(MENU)
                .autoScroll()
                .highlightSymbol("")
                .highlightStyle(Style.EMPTY.reversed())
                .scrollbar(ScrollBarPolicy.AS_NEEDED);
    }

    private void checked(DaemonStatus result) {
        boolean first = status == null;
        status = result;
        if (first && result.state() != DaemonState.RUNNING && ui.screens().top() == this) {
            failures.openStartScreen();
        }
    }

    @Override
    public String title() {
        return "menu";
    }

    @Override
    public String focus() {
        return MENU;
    }

    @Override
    public void opened() {
        checks.refreshNow();
    }

    @Override
    public void tick(Instant now) {
        checks.tick(now);
    }

    @Override
    public void closed() {
        checks.stop();
    }

    @Override
    public String status() {
        if (status == null) {
            return "Daemon: checking...";
        }
        return status.state() == DaemonState.RUNNING
                ? "Daemon: running"
                : "Daemon: not available, see daemon start";
    }

    @Override
    public Element element(boolean active) {
        return new Sized(size -> {
            boolean wide = size.width() >= DESCRIPTIONS_FROM;
            if (!filled || wide != descriptions) {
                filled = true;
                descriptions = wide;
                list.items(lines(wide));
            }
            list.focusable(active);
            return list;
        });
    }

    private String[] lines(boolean wide) {
        return entries.stream()
                .map(entry -> wide
                        ? entry.name() + " ".repeat(Math.max(1, NAME_WIDTH - entry.name().length())) + entry.description()
                        : entry.name())
                .toArray(String[]::new);
    }

    @Override
    public List<Action> actions() {
        return List.of(new Action(Shortcut.OPEN, "open", true, this::open));
    }

    private void open() {
        int index = list.selected();
        if (index >= 0 && index < entries.size()) {
            ui.screens().push(entries.get(index).screen().get());
        }
    }
}
