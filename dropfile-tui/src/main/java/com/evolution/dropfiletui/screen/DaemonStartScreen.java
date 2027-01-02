package com.evolution.dropfiletui.screen;

import com.evolution.dropfile.client.DaemonProbe;
import com.evolution.dropfile.client.DaemonStarter;
import com.evolution.dropfile.client.DaemonState;
import com.evolution.dropfile.client.DaemonStatus;
import com.evolution.dropfiletui.app.AutoRefresh;
import com.evolution.dropfiletui.app.UiContext;
import com.evolution.dropfiletui.component.Action;
import com.evolution.dropfiletui.component.Button;
import com.evolution.dropfiletui.component.ErrorDialog;
import com.evolution.dropfiletui.component.Lines;
import com.evolution.dropfiletui.component.Screen;
import com.evolution.dropfiletui.component.Shortcut;
import com.evolution.dropfiletui.component.Sized;
import com.evolution.dropfiletui.config.TuiApplicationProperties;
import com.evolution.dropfiletui.text.DisplayText;
import dev.tamboui.layout.Size;
import dev.tamboui.toolkit.Toolkit;
import dev.tamboui.toolkit.element.Element;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Says why the daemon cannot be used and starts it. */
public class DaemonStartScreen implements Screen {

    private static final String START = "start";

    private static final Duration SLOW = Duration.ofSeconds(60);

    private final UiContext ui;

    private final TuiApplicationProperties properties;

    private final Optional<DaemonStarter> starter;

    private final AutoRefresh<DaemonStatus> checks;

    private DaemonStatus status;

    private Process process;

    private boolean starting;

    private Instant startedAt;

    private Instant now = Instant.EPOCH;

    private Integer exitCode;

    public DaemonStartScreen(UiContext ui, TuiApplicationProperties properties, DaemonProbe probe,
                             Optional<DaemonStarter> starter) {
        this.ui = ui;
        this.properties = properties;
        this.starter = starter;
        this.checks = new AutoRefresh<>(ui.tasks(), Duration.ofMillis(500), probe::check, this::checked,
                failure -> checked(new DaemonStatus(DaemonState.NO_ANSWER, String.valueOf(failure.getMessage()))));
    }

    @Override
    public String title() {
        return "daemon start";
    }

    @Override
    public String focus() {
        return START;
    }

    @Override
    public void opened() {
        checks.refreshNow();
    }

    @Override
    public void closed() {
        checks.stop();
    }

    @Override
    public void tick(Instant instant) {
        now = instant;
        if (starting) {
            if (startedAt == null) {
                startedAt = instant;
            }
            if (process != null && !process.isAlive()) {
                exitCode = process.exitValue();
                process = null;
                starting = false;
            }
        }
        checks.tick(instant);
    }

    private void checked(DaemonStatus result) {
        status = result;
        if (result.state() == DaemonState.RUNNING) {
            ui.messages().show("The daemon is running");
            ui.screens().close(this);
        }
    }

    private boolean startAvailable() {
        return !starting && starter.isPresent() && status != null && status.state() == DaemonState.NOT_RUNNING;
    }

    @Override
    public List<Action> actions() {
        return List.of(
                new Action(Shortcut.OPEN, "start", startAvailable(), this::start),
                new Action(Shortcut.BACK, "menu", true, ui.screens()::closeToFirst));
    }

    private void start() {
        starting = true;
        startedAt = null;
        exitCode = null;
        DaemonStarter daemonStarter = starter.orElseThrow();
        ui.tasks().run(daemonStarter::start, started -> process = started, failure -> {
            starting = false;
            ui.screens().push(new ErrorDialog(ui.screens(), "daemon start failed",
                    String.valueOf(failure.getMessage()), failure));
        });
    }

    @Override
    public Element element(boolean active) {
        return new Sized(size -> content(active, size));
    }

    private Element content(boolean active, Size size) {
        List<String> paragraphs = paragraphs();
        List<String> lines = new ArrayList<>();
        for (String paragraph : paragraphs) {
            if (!lines.isEmpty()) {
                lines.add("");
            }
            lines.addAll(DisplayText.wrapWords(DisplayText.clean(paragraph), size.width()));
        }
        Lines text = new Lines().addAll(lines);
        dev.tamboui.toolkit.elements.Column column = Toolkit.column(text.length(text.count()));
        if (startAvailable()) {
            Button button = new Button(START, "Start");
            if (!active) {
                button.focusable(false);
            }
            column.add(Toolkit.text("").length(1));
            column.add(Toolkit.row(button.length(9)).length(1));
        }
        return column;
    }

    private List<String> paragraphs() {
        String address = properties.daemonHost + ":" + properties.daemonPort;
        String logs = properties.applicationHome == null ? "" : properties.applicationHome.resolve("logs").toString();
        List<String> paragraphs = new ArrayList<>();
        if (starting) {
            Duration passed = startedAt == null ? Duration.ZERO : Duration.between(startedAt, now);
            paragraphs.add("Starting the daemon... " + passed.toSeconds() + " s");
            if (passed.compareTo(SLOW) >= 0) {
                paragraphs.add("It does not answer yet. Look into " + logs);
            }
            return paragraphs;
        }
        if (exitCode != null) {
            paragraphs.add("The daemon stopped right after the start, exit code " + exitCode + ". Look into " + logs);
        }
        if (status == null) {
            paragraphs.add("Looking for the daemon at " + address + "...");
            return paragraphs;
        }
        switch (status.state()) {
            case RUNNING -> paragraphs.add("The daemon is running");
            case NOT_RUNNING -> {
                paragraphs.add("The daemon is not running at " + address + ".");
                if (starter.isEmpty()) {
                    paragraphs.add("It cannot be started from here, because dropft was not started by its launcher. "
                            + "Start the daemon yourself.");
                }
            }
            case REJECTED -> {
                paragraphs.add("A program answers at " + address
                        + ", but not as the daemon of this installation (" + status.detail() + ").");
                paragraphs.add("A daemon that is starting looks like this for some seconds. If it stays so, "
                        + "another daemon or another program uses the port.");
            }
            case TOKEN_UNREADABLE -> {
                paragraphs.add("The token of the daemon cannot be read from " + properties.daemonSecretsDirectory + ".");
                paragraphs.add(status.detail());
            }
            case NO_ANSWER -> {
                paragraphs.add("The daemon at " + address + " does not answer.");
                paragraphs.add(status.detail());
            }
        }
        return paragraphs;
    }
}
