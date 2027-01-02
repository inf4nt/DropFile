package com.evolution.dropfiletui.screen;

import com.evolution.dropfile.client.DaemonProbe;
import com.evolution.dropfile.client.DaemonStarter;
import com.evolution.dropfile.client.DaemonState;
import com.evolution.dropfile.client.DaemonStatus;
import com.evolution.dropfiletui.app.TestUi;
import com.evolution.dropfiletui.config.TuiApplicationProperties;
import dev.tamboui.tui.event.KeyCode;
import org.junit.jupiter.api.Test;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class DaemonStartScreenTest {

    private static final TuiApplicationProperties PROPERTIES = new TuiApplicationProperties(
            Path.of("/opt/dropfile"), Path.of("/opt/dropfile/conf"), Path.of("/opt/dropfile/conf"),
            "127.0.0.1", 18181, 1000);

    private volatile DaemonStatus status = new DaemonStatus(DaemonState.NOT_RUNNING, "");

    private volatile int starts;

    private final DaemonProbe probe = new DaemonProbe(null, null, null, null) {
        @Override
        public DaemonStatus check() {
            return status;
        }
    };

    private static class FakeProcess extends Process {

        private volatile Integer exit;

        @Override
        public java.io.OutputStream getOutputStream() {
            return null;
        }

        @Override
        public java.io.InputStream getInputStream() {
            return null;
        }

        @Override
        public java.io.InputStream getErrorStream() {
            return null;
        }

        @Override
        public int waitFor() {
            return exit;
        }

        @Override
        public int exitValue() {
            if (exit == null) {
                throw new IllegalThreadStateException();
            }
            return exit;
        }

        @Override
        public void destroy() {
        }
    }

    private final FakeProcess process = new FakeProcess();

    private final DaemonStarter starter = new DaemonStarter(Path.of("/opt/dropfile"), false) {
        @Override
        public Process start() {
            starts++;
            return process;
        }
    };

    private TestUi start(Optional<DaemonStarter> daemonStarter) {
        TestUi ui = new TestUi(40, 12, context -> new MenuScreen(context, probe, List.of(), new Failures(context,
                () -> new DaemonStartScreen(context, PROPERTIES, probe, daemonStarter))));
        ui.awaitText("is not running");
        return ui;
    }

    private void passTime(TestUi ui, Duration duration) {
        ui.clock.forward(duration);
        ui.tick();
    }

    @Test
    void opensByItselfAndEnterStartsTheDaemonUntilItRuns() {
        try (TestUi ui = start(Optional.of(starter))) {
            assertThat(ui.screen()).contains("daemon start", "[ Start ]");
            ui.key(KeyCode.ENTER);
            ui.await(() -> starts == 1);
            passTime(ui, Duration.ofSeconds(1));
            assertThat(ui.screen()).contains("Starting the daemon...").doesNotContain("[ Start ]");
            ui.key(KeyCode.ENTER);
            assertThat(starts).isEqualTo(1);

            status = new DaemonStatus(DaemonState.RUNNING, "");
            ui.await(() -> {
                passTime(ui, Duration.ofSeconds(1));
                return ui.screen().contains("The daemon is running");
            });
            assertThat(ui.screen()).contains("dropft: menu");
        }
    }

    @Test
    void saysThatTheDaemonStoppedRightAfterTheStart() {
        try (TestUi ui = start(Optional.of(starter))) {
            ui.key(KeyCode.ENTER);
            ui.await(() -> starts == 1);
            ui.runTasks();
            process.exit = 1;
            ui.await(() -> {
                passTime(ui, Duration.ofSeconds(1));
                return ui.screen().contains("exit code 1");
            });
        }
    }

    @Test
    void withoutALauncherThereIsNoButton() {
        try (TestUi ui = start(Optional.empty())) {
            assertThat(ui.screen()).contains("was not started by its").doesNotContain("[ Start ]");
            ui.key(KeyCode.ESCAPE);
            assertThat(ui.screen()).contains("dropft: menu", "Daemon: not available");
        }
    }

    @Test
    void aMissingLauncherIsAnErrorDialog() {
        DaemonStarter missing = new DaemonStarter(Path.of("/opt/dropfile"), false) {
            @Override
            public Process start() throws IOException {
                throw new FileNotFoundException("Daemon start failed. Executable file not found: /opt/dropfd");
            }
        };
        try (TestUi ui = start(Optional.of(missing))) {
            ui.key(KeyCode.ENTER);
            ui.awaitText("daemon start failed");
            assertThat(ui.screen()).contains("Executable");
        }
    }
}
