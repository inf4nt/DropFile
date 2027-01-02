package com.evolution.dropfiletui.screen;

import com.evolution.dropfiletui.app.UiContext;
import com.evolution.dropfiletui.component.ErrorDialog;
import com.evolution.dropfiletui.daemon.DaemonException;

import java.util.function.Supplier;

/** Where a failed call is shown. */
public class Failures {

    private final UiContext ui;

    private final Supplier<DaemonStartScreen> startScreen;

    public Failures(UiContext ui, Supplier<DaemonStartScreen> startScreen) {
        this.ui = ui;
        this.startScreen = startScreen;
    }

    /** For something the user asked for. */
    public void show(String what, Throwable failure) {
        if (isUnavailable(failure)) {
            openStartScreen();
            return;
        }
        ui.screens().push(new ErrorDialog(ui.screens(), what + " failed", text(failure), failure));
    }

    public boolean isUnavailable(Throwable failure) {
        return failure instanceof DaemonException e && e.kind() == DaemonException.Kind.UNAVAILABLE;
    }

    /** Does nothing if it is already on top. */
    public void openStartScreen() {
        if (!(ui.screens().base() instanceof DaemonStartScreen)) {
            ui.screens().push(startScreen.get());
        }
    }

    /** A new one, for the menu entry "daemon start". */
    public DaemonStartScreen startScreen() {
        return startScreen.get();
    }

    public String text(Throwable failure) {
        String message = failure.getMessage();
        return message == null ? failure.getClass().getSimpleName() : message;
    }
}
