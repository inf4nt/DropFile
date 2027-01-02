package com.evolution.dropfiletui.app;

import com.evolution.dropfiletui.component.Action;
import com.evolution.dropfiletui.component.ChoiceDialog;
import com.evolution.dropfiletui.component.ConfirmDialog;
import com.evolution.dropfiletui.component.ErrorDialog;
import com.evolution.dropfiletui.component.Screen;
import com.evolution.dropfiletui.component.ScreenStack;
import com.evolution.dropfiletui.component.Shortcut;
import com.evolution.dropfiletui.component.Sized;
import com.evolution.dropfiletui.text.DisplayText;
import dev.tamboui.layout.Size;
import dev.tamboui.toolkit.Toolkit;
import dev.tamboui.toolkit.app.ToolkitRunner;
import dev.tamboui.toolkit.element.Element;
import dev.tamboui.toolkit.event.EventResult;
import dev.tamboui.tui.error.ErrorAction;
import dev.tamboui.tui.error.ErrorContext;
import dev.tamboui.tui.error.RenderError;
import dev.tamboui.tui.error.RenderErrorHandler;
import dev.tamboui.tui.event.Event;
import dev.tamboui.tui.event.KeyEvent;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

/** The frame around the screens: keys, title, message and hints, list of actions, quit, pause, errors. */
public class TuiApplication implements RenderErrorHandler {

    /** The smallest terminal: a phone in portrait orientation with its keyboard open. */
    private static final int MIN_WIDTH = 40;

    private static final int MIN_HEIGHT = 12;

    private static final Duration TICK = Duration.ofMillis(250);

    private static final Duration PAUSE_AFTER = Duration.ofMinutes(20);

    private static final String INTERNAL_ERROR = "Internal error";

    private final UiContext ui;

    private final Screen menu;

    private final Supplier<List<String>> unfinished;

    private final Clock clock;

    private final AtomicBoolean tickWaits = new AtomicBoolean();

    private Instant lastInput;

    private boolean causedByTask;

    private boolean quitting;

    private Size size = new Size(80, 24);

    private Screen internalError;

    private Screen quitQuestion;

    private Throwable failure;

    /** @param unfinished names of the work that would be lost by leaving now */
    public TuiApplication(UiContext ui, Screen menu, Supplier<List<String>> unfinished, Clock clock) {
        this.ui = ui;
        this.menu = menu;
        this.unfinished = unfinished;
        this.clock = clock;
        this.lastInput = clock.instant();
    }

    /** Connects focus, tasks and keys with the runner, opens the menu, and blocks until the user quits. */
    public void run(ToolkitRunner runner) throws Exception {
        ui.screens().focus().use(runner.focusManager());
        ui.tasks().connect(action -> runner.tuiRunner().dispatch(new UiTask(action)));
        runner.eventRouter().addGlobalHandler(event -> {
            EventResult result = handle(event);
            if (quitting) {
                runner.quit();
            }
            return result;
        });
        runner.scheduleWithFixedDelay(this::requestTick, TICK);
        open();
        runner.run(this::element);
    }

    private void requestTick() {
        // at most one tick waits, so that a slow terminal does not collect them
        if (tickWaits.compareAndSet(false, true)) {
            ui.tasks().onUiThread(() -> {
                tickWaits.set(false);
                tick();
            });
        }
    }

    void open() {
        ui.screens().push(menu);
    }

    void tick() {
        if (!paused()) {
            ui.screens().top().tick(clock.instant());
        }
    }

    private boolean paused() {
        return Duration.between(lastInput, clock.instant()).compareTo(PAUSE_AFTER) >= 0;
    }

    boolean quitting() {
        return quitting;
    }

    public Optional<Throwable> failure() {
        return Optional.ofNullable(failure);
    }

    @Override
    public ErrorAction handle(RenderError error, ErrorContext context) {
        if (internalError != null && ui.screens().top() == internalError) {
            failure = error.cause();
            context.quit();
            return ErrorAction.QUIT_IMMEDIATELY;
        }
        String message = String.valueOf(error.cause().getMessage());
        internalError = new ErrorDialog(ui.screens(), INTERNAL_ERROR, message, error.cause());
        ui.screens().push(internalError);
        return ErrorAction.SUPPRESS;
    }

    /** The only global handler. */
    EventResult handle(Event event) {
        if (event instanceof UiTask task) {
            causedByTask = true;
            task.action().run();
            return EventResult.HANDLED;
        }
        if (!(event instanceof KeyEvent key)) {
            return EventResult.UNHANDLED;
        }
        lastInput = clock.instant();
        handleKey(key);
        return EventResult.HANDLED;
    }

    private void handleKey(KeyEvent key) {
        ScreenStack screens = ui.screens();
        if (Shortcut.QUIT.matches(key)) {
            quit();
            return;
        }
        if (tooSmall()) {
            return;
        }
        Screen top = screens.top();
        List<Action> actions = top.actions();
        for (Action action : actions) {
            if (action.run() != null && action.shortcut() != Shortcut.NONE && action.shortcut().matches(key)) {
                run(action);
                return;
            }
        }
        if (top.overlay()) {
            return;
        }
        if (Shortcut.HELP.matches(key) || Shortcut.OPEN.matches(key)) {
            openActions(top);
        } else if (Shortcut.BACK.matches(key)) {
            if (screens.size() > 1) {
                screens.close(top);
            } else {
                quit();
            }
        }
    }

    /** While work would be lost, the first request to leave asks; a quit key in that question quits. */
    private void quit() {
        List<String> names = unfinished.get();
        if (names.isEmpty() || quitQuestion != null && ui.screens().top() == quitQuestion) {
            quitting = true;
            return;
        }
        quitQuestion = new ConfirmDialog(ui.screens(), "quit",
                "Files are still being added. Those that wait will not be added. Quit?", names, 0,
                () -> quitting = true);
        ui.screens().push(quitQuestion);
    }

    private void run(Action action) {
        if (action.enabled()) {
            action.run().run();
        } else {
            ui.messages().show("Not available now: " + action.name());
        }
    }

    private void openActions(Screen screen) {
        List<Action> actions = screen.actions().stream()
                .filter(action -> action.run() != null)
                .toList();
        List<String> lines = new ArrayList<>();
        for (Action action : actions) {
            String line = "%-11s%s".formatted(action.shortcut().label(), action.name());
            lines.add(action.enabled() ? line : line + " (not available now)");
        }
        ui.screens().push(new ChoiceDialog(ui.screens(), "Actions: " + screen.title(),
                List.of("Enter runs a line. Esc: back, Ctrl+Q: quit"), lines, 0,
                index -> {
                    Action chosen = actions.get(index);
                    // the action of this moment: what is possible may have changed while the list was open
                    Action current = screen.actions().stream()
                            .filter(a -> a.name().equals(chosen.name()) && a.run() != null)
                            .findFirst()
                            .orElse(chosen);
                    run(current);
                }));
    }

    private boolean tooSmall() {
        return size.width() < MIN_WIDTH || size.height() < MIN_HEIGHT;
    }

    /** The whole picture, built anew for every frame. */
    Element element() {
        if (!causedByTask) {
            lastInput = clock.instant();
        }
        causedByTask = false;
        return new Sized(area -> {
            size = area;
            return frame(area);
        });
    }

    private Element frame(Size area) {
        if (tooSmall()) {
            return Toolkit.text("Need %dx%d, now %dx%d".formatted(MIN_WIDTH, MIN_HEIGHT, area.width(), area.height()));
        }
        ScreenStack screens = ui.screens();
        Screen top = screens.top();
        Screen base = screens.base();
        int width = area.width();
        String marker = paused() ? "paused, press a key" : "";
        String title = DisplayText.fitEnd("dropft: " + DisplayText.clean(base.title()),
                width - (marker.isEmpty() ? 0 : marker.length() + 1));
        String message = ui.messages().text();
        if (message.isEmpty()) {
            message = base.status();
        }
        Element content = top.overlay()
                ? Toolkit.stack(base.element(false), top.element(true))
                : base.element(true);
        return Toolkit.column(
                Toolkit.row(Toolkit.text(title).fill(), Toolkit.text(marker).length(marker.length())).bold().length(1),
                Toolkit.stack(content).fill(),
                // cut in the middle: the end of a message says what happened
                Toolkit.text(DisplayText.fitMiddle(DisplayText.clean(message), width)).length(1),
                Toolkit.text(hints(top, width)).dim().length(1));
    }

    private String hints(Screen top, int width) {
        List<Action> actions = top.actions();
        String back = actions.stream()
                .filter(action -> action.shortcut() == Shortcut.BACK)
                .map(Action::name)
                .findFirst()
                .orElse(ui.screens().size() == 1 ? "quit" : "back");
        String end = "Esc " + back + (top.overlay() ? "" : "  ^G actions");
        StringBuilder hints = new StringBuilder();
        for (Action action : actions) {
            if (!action.enabled() || action.shortcut() == Shortcut.NONE || action.shortcut() == Shortcut.BACK) {
                continue;
            }
            String hint = action.shortcut().hint() + " " + action.name();
            if (hints.length() + hint.length() + 2 + end.length() <= width) {
                hints.append(hint).append("  ");
            }
        }
        return hints.append(end).toString();
    }
}
