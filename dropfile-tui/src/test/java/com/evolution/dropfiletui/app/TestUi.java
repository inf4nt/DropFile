package com.evolution.dropfiletui.app;

import com.evolution.dropfiletui.component.Focus;
import com.evolution.dropfiletui.component.Screen;
import com.evolution.dropfiletui.component.ScreenStack;
import dev.tamboui.buffer.Buffer;
import dev.tamboui.layout.Rect;
import dev.tamboui.terminal.Frame;
import dev.tamboui.toolkit.element.DefaultRenderContext;
import dev.tamboui.toolkit.element.Element;
import dev.tamboui.toolkit.element.ElementRegistry;
import dev.tamboui.toolkit.event.EventRouter;
import dev.tamboui.toolkit.focus.FocusManager;
import dev.tamboui.tui.bindings.BindingSets;
import dev.tamboui.tui.error.ErrorAction;
import dev.tamboui.tui.error.ErrorContext;
import dev.tamboui.tui.error.RenderError;
import dev.tamboui.tui.event.Event;
import dev.tamboui.tui.event.KeyCode;
import dev.tamboui.tui.event.KeyEvent;
import dev.tamboui.tui.event.KeyModifiers;
import dev.tamboui.tui.event.PasteEvent;

import java.io.PrintStream;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

/** The application without a terminal: draws into a buffer and takes events, like the Toolkit runner. */
public class TestUi implements AutoCloseable {

    public static class MovedClock extends Clock {

        private Instant now = Instant.parse("2027-01-01T10:00:00Z");

        public void forward(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    public final MovedClock clock = new MovedClock();

    /** Names of work that leaving would lose. */
    public final List<String> unfinished = new ArrayList<>();

    public final UiContext ui;

    public final TuiApplication application;

    private final FocusManager focusManager = new FocusManager();

    private final EventRouter router = new EventRouter(focusManager, new ElementRegistry());

    private final DefaultRenderContext context = new DefaultRenderContext(focusManager, router);

    private final BlockingQueue<Runnable> tasks = new LinkedBlockingQueue<>();

    private int width;

    private int height;

    private Buffer buffer;

    private boolean ended;

    public TestUi(int width, int height, Function<UiContext, Screen> first) {
        this.width = width;
        this.height = height;
        Focus focus = new Focus();
        BackgroundTasks background = new BackgroundTasks();
        this.ui = new UiContext(new ScreenStack(focus), background, new MessageLine(clock));
        this.application = new TuiApplication(ui, first.apply(ui), () -> List.copyOf(unfinished), clock);
        context.setBindings(BindingSets.defaults());
        focus.use(focusManager);
        background.connect(tasks::add);
        router.addGlobalHandler(application::handle);
        application.open();
        draw();
    }

    public void resize(int width, int height) {
        this.width = width;
        this.height = height;
        draw();
    }

    public void draw() {
        try {
            focusManager.clearFocusables();
            router.clear();
            Rect area = new Rect(0, 0, width, height);
            buffer = Buffer.empty(area);
            Element root = application.element();
            root.render(Frame.forTesting(buffer), area, context);
            context.registerElement(root, area);
            List<String> order = focusManager.focusOrder();
            if (!order.isEmpty() && (focusManager.focusedId() == null || !order.contains(focusManager.focusedId()))) {
                focusManager.setFocus(order.getFirst());
            }
        } catch (RuntimeException e) {
            fail(e);
        }
    }

    private void fail(RuntimeException e) {
        ErrorAction action = application.handle(RenderError.from(e), new ErrorContext() {
            @Override
            public PrintStream errorOutput() {
                return System.err;
            }

            @Override
            public void quit() {
                ended = true;
            }
        });
        if (action != ErrorAction.SUPPRESS) {
            ended = true;
        }
    }

    public void send(Event event) {
        try {
            router.route(event);
        } catch (RuntimeException e) {
            fail(e);
        }
        // the runner draws again with the next tick at the latest
        if (!ended) {
            draw();
        }
    }

    public void key(KeyCode code) {
        send(KeyEvent.ofKey(code));
    }

    public void key(KeyCode code, KeyModifiers modifiers) {
        send(KeyEvent.ofKey(code, modifiers));
    }

    public void key(char c) {
        send(KeyEvent.ofChar(c));
    }

    public void ctrl(char c) {
        send(KeyEvent.ofChar(c, KeyModifiers.CTRL));
    }

    public void type(String text) {
        text.chars().forEach(c -> key((char) c));
    }

    public void paste(String text) {
        send(new PasteEvent(text));
    }

    public void tick() {
        tasks.add(application::tick);
        runTasks();
    }

    /** Runs what waits for the UI thread. */
    public void runTasks() {
        Runnable task;
        while ((task = tasks.poll()) != null) {
            send(new UiTask(task));
        }
    }

    /** Runs results of background work until the condition holds; fails after 5 seconds. */
    public void await(BooleanSupplier condition) {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() > end) {
                throw new AssertionError("Not reached. The screen:\n" + screen());
            }
            try {
                Runnable task = tasks.poll(20, TimeUnit.MILLISECONDS);
                if (task != null) {
                    send(new UiTask(task));
                }
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        }
    }

    public void awaitText(String text) {
        await(() -> screen().contains(text));
    }

    public String screen() {
        StringBuilder screen = new StringBuilder();
        for (int y = 0; y < height; y++) {
            StringBuilder line = new StringBuilder();
            for (int x = 0; x < width; x++) {
                line.append(buffer.get(x, y).symbol());
            }
            screen.append(line.toString().stripTrailing()).append('\n');
        }
        return screen.toString();
    }

    public boolean ended() {
        return ended;
    }

    public boolean quit() {
        return application.quitting();
    }

    public String focused() {
        return focusManager.focusedId();
    }

    @Override
    public void close() {
        ui.tasks().close();
    }
}
