package com.evolution.dropfiletui.screen;

import com.evolution.dropfile.common.dto.DaemonInfoResponseDTO;
import com.evolution.dropfiletui.app.TestUi;
import com.evolution.dropfiletui.config.TuiApplicationProperties;
import com.evolution.dropfiletui.daemon.DaemonApi;
import com.evolution.dropfiletui.daemon.DaemonException;
import dev.tamboui.tui.event.KeyCode;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;

class DaemonScreenTest {

    private static final TuiApplicationProperties PROPERTIES = new TuiApplicationProperties(
            null, Path.of("/opt/conf"), Path.of("/opt/conf"), "127.0.0.1", 18181, 1000);

    private final List<String> calls = new CopyOnWriteArrayList<>();

    private volatile DaemonException failure;

    private final DaemonApi daemon = new DaemonApi(null, null) {
        @Override
        public DaemonInfoResponseDTO info() throws DaemonException {
            calls.add("info");
            if (failure != null) {
                throw failure;
            }
            return new DaemonInfoResponseDTO(Map.of("javaVersion", "25"), Map.of("serverPort", "18181"),
                    Map.of("wireless", List.of(Map.of("inetAddress", "192.0.2.10", "display", "wlan0"))));
        }

        @Override
        public void shutdownDaemon() {
            calls.add("shutdown");
        }

        @Override
        public void resetCaches() {
            calls.add("cache-reset");
        }
    };

    private TestUi start() {
        TestUi ui = new TestUi(60, 20, context -> new DaemonScreen(context, daemon,
                new Failures(context, () -> {
                    throw new IllegalStateException("start screen");
                }), PROPERTIES));
        ui.awaitText("serverPort");
        return ui;
    }

    @Test
    void showsTheValuesInOrderAndRefreshesEveryFiveSeconds() {
        try (TestUi ui = start()) {
            String screen = ui.screen();
            assertThat(screen).contains("dropft", "127.0.0.1:18181", "192.0.2.10  wlan0");
            assertThat(screen.indexOf("Address")).isLessThan(screen.indexOf("Secrets folder"));
            assertThat(screen.indexOf("wireless")).isLessThan(screen.indexOf("serverPort"));
            assertThat(screen.indexOf("serverPort")).isLessThan(screen.indexOf("javaVersion"));

            ui.tick();
            ui.clock.forward(Duration.ofSeconds(5));
            ui.tick();
            ui.await(() -> calls.size() == 2);
        }
    }

    @Test
    void shutdownAsksFirstWithNoAsTheDefault() {
        try (TestUi ui = start()) {
            ui.ctrl('g');
            ui.key(KeyCode.ENTER);
            assertThat(ui.screen()).contains("Stop the daemon?");
            ui.key(KeyCode.ENTER);
            assertThat(calls).doesNotContain("shutdown");

            ui.ctrl('g');
            ui.key(KeyCode.ENTER);
            ui.key(KeyCode.TAB);
            ui.key(KeyCode.ENTER);
            ui.awaitText("The daemon is stopping");
            assertThat(calls).contains("shutdown");
        }
    }

    @Test
    void cacheResetRunsAtOnce() {
        try (TestUi ui = start()) {
            ui.ctrl('g');
            ui.key(KeyCode.DOWN);
            ui.key(KeyCode.ENTER);
            ui.awaitText("The caches are reset");
        }
    }

    @Test
    void aLaterFailureKeepsTheValues() {
        try (TestUi ui = start()) {
            ui.tick();
            failure = new DaemonException(DaemonException.Kind.UNEXPECTED, "HTTP status 503", null);
            ui.ctrl('r');
            ui.awaitText("Not updated since");
            assertThat(ui.screen()).contains("serverPort", "HTTP status 503");
        }
    }
}
