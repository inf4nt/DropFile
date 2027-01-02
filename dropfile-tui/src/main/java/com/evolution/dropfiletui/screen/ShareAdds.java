package com.evolution.dropfiletui.screen;

import com.evolution.dropfiletui.app.UiContext;
import com.evolution.dropfiletui.component.ErrorDialog;
import com.evolution.dropfiletui.daemon.DaemonApi;
import com.evolution.dropfiletui.text.DisplayText;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * Shares files one after another. It belongs to the application and not to the screen, so leaving the section
 * does not stop it. Only for the UI thread.
 */
public class ShareAdds {

    public record Request(Path file, String alias, Long timeoutMillis) {

        String name() {
            return alias != null ? alias : String.valueOf(file.getFileName());
        }
    }

    private final UiContext ui;

    private final DaemonApi daemon;

    private final Failures failures;

    private final Clock clock;

    private final Deque<Request> waiting = new ArrayDeque<>();

    private Request current;

    private Instant started;

    public ShareAdds(UiContext ui, DaemonApi daemon, Failures failures, Clock clock) {
        this.ui = ui;
        this.daemon = daemon;
        this.failures = failures;
        this.clock = clock;
    }

    public void add(Request request) {
        waiting.add(request);
        next();
    }

    /** The names of the files that are not added yet. */
    public List<String> unfinished() {
        List<String> names = new ArrayList<>();
        if (current != null) {
            names.add(current.name());
        }
        waiting.forEach(request -> names.add(request.name()));
        return names;
    }

    /** "Adding report.pdf, SHA-256, 0:35, 2 waiting", or empty. */
    public String status() {
        if (current == null) {
            return "";
        }
        long seconds = Duration.between(started, clock.instant()).toSeconds();
        // the whole line fits 40 columns
        String status = "Adding %s, SHA-256, %d:%02d".formatted(DisplayText.fitMiddle(
                DisplayText.clean(current.name()), waiting.isEmpty() ? 14 : 7), seconds / 60, seconds % 60);
        return waiting.isEmpty() ? status : status + ", " + waiting.size() + " waiting";
    }

    private void next() {
        if (current != null || waiting.isEmpty()) {
            return;
        }
        Request request = waiting.remove();
        current = request;
        started = clock.instant();
        ui.tasks().run(() -> {
            daemon.share(request.file(), request.alias(), request.timeoutMillis());
            return request;
        }, done -> {
            current = null;
            ui.messages().show("Shared: " + DisplayText.clean(done.name()));
            next();
        }, this::failed);
    }

    private void failed(Throwable failure) {
        if (failures.isUnavailable(failure)) {
            String names = String.join(", ", unfinished());
            current = null;
            waiting.clear();
            ui.screens().push(new ErrorDialog(ui.screens(), "share add",
                    "Not added: " + names + "\n" + failures.text(failure), failure));
            return;
        }
        String name = current.name();
        current = null;
        ui.screens().push(new ErrorDialog(ui.screens(), "share add " + name, failures.text(failure), failure));
        next();
    }
}
