package com.evolution.dropfiletui.screen;

import com.evolution.dropfiletui.app.AutoRefresh;
import com.evolution.dropfiletui.app.UiContext;
import com.evolution.dropfiletui.component.Screen;
import com.evolution.dropfiletui.daemon.DaemonException;
import com.evolution.dropfiletui.text.Times;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

/** A section: it loads its data again and again and runs what the user asks for. */
public abstract class LiveScreen<D> implements Screen {

    protected interface VoidCall {
        void execute() throws DaemonException;
    }

    private final String title;

    private final UiContext ui;

    private final Failures failures;

    private final AutoRefresh<D> refresh;

    private boolean loaded;

    /** Set with the first tick after a load. */
    private Instant loadedAt;

    private String stale = "";

    private String running;

    protected LiveScreen(String title, UiContext ui, Failures failures, Duration period, Callable<D> load) {
        this.title = title;
        this.ui = ui;
        this.failures = failures;
        this.refresh = new AutoRefresh<>(ui.tasks(), period, load, this::loaded, this::failed);
    }

    protected abstract void show(D data);

    /** The first load failed. */
    protected abstract void showError(String message);

    private void loaded(D data) {
        loaded = true;
        loadedAt = null;
        stale = "";
        show(data);
    }

    private void failed(Throwable failure) {
        if (!loaded) {
            showError(failures.text(failure));
        } else {
            String since = loadedAt == null ? "" : " since " + Times.seconds(loadedAt);
            stale = "Not updated" + since + ": " + failures.text(failure);
        }
        if (failures.isUnavailable(failure)) {
            failures.openStartScreen();
        }
    }

    /** Runs a call the user asked for; busy() is true meanwhile; then the data is loaded again. */
    protected <R> void run(String what, Callable<R> call, Consumer<R> onSuccess) {
        if (busy()) {
            ui.messages().show("Not available now: " + what);
            return;
        }
        running = what;
        ui.tasks().run(call, result -> {
            running = null;
            onSuccess.accept(result);
            refresh.refreshNow();
        }, failure -> {
            running = null;
            failures.show(what, failure);
            if (!failures.isUnavailable(failure)) {
                refresh.refreshNow();
            }
        });
    }

    protected void execute(String what, String done, VoidCall call) {
        run(what, () -> {
            call.execute();
            return done;
        }, message -> ui.messages().show(message));
    }

    protected boolean busy() {
        return running != null;
    }

    protected UiContext ui() {
        return ui;
    }

    protected void refreshNow() {
        refresh.refreshNow();
    }

    @Override
    public String title() {
        return title;
    }

    @Override
    public String status() {
        return running != null ? running + "..." : stale;
    }

    @Override
    public void opened() {
        refresh.refreshNow();
    }

    @Override
    public void tick(Instant now) {
        if (loaded && loadedAt == null) {
            loadedAt = now;
        }
        refresh.tick(now);
    }

    @Override
    public void closed() {
        refresh.stop();
    }
}
