package com.evolution.dropfiletui.screen;

import com.evolution.dropfile.common.dto.ApiConnectionsAccessInfoResponseDTO;
import com.evolution.dropfiletui.app.TestUi;
import com.evolution.dropfiletui.daemon.DaemonApi;
import dev.tamboui.tui.event.KeyCode;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;

class AccessScreenTest {

    private final List<ApiConnectionsAccessInfoResponseDTO> rows = new CopyOnWriteArrayList<>();

    private final DaemonApi daemon = new DaemonApi(null, null) {
        @Override
        public List<ApiConnectionsAccessInfoResponseDTO> accessKeys() {
            return new ArrayList<>(rows);
        }

        @Override
        public ApiConnectionsAccessInfoResponseDTO generateAccessKey() {
            ApiConnectionsAccessInfoResponseDTO row = new ApiConnectionsAccessInfoResponseDTO("abcdef0123456789",
                    "fake-fake-fake", 600_000, Instant.now().plus(Duration.ofMinutes(10)),
                    List.of("dropf connections connect http://192.0.2.10:18181 --secret"), Instant.now());
            rows.add(row);
            return row;
        }
    };

    @Test
    void aNewKeyIsShownInItsDetailsOnlyAndGoesWhenItWasUsed() {
        try (TestUi ui = new TestUi(40, 20, context -> new AccessScreen(context, daemon,
                new Failures(context, () -> {
                    throw new IllegalStateException("start screen");
                }), java.time.Clock.systemUTC()))) {
            ui.awaitText("No access keys");
            ui.ctrl('n');
            ui.awaitText("fake-fake-fake");
            assertThat(ui.screen()).contains("Command 1 of 1");

            ui.key(KeyCode.ESCAPE);
            ui.awaitText("abcdef0123456789");
            assertThat(ui.screen()).doesNotContain("fake-fake-fake");

            ui.key(KeyCode.ENTER);
            rows.clear();
            ui.tick();
            ui.clock.forward(Duration.ofSeconds(3));
            ui.await(() -> {
                ui.tick();
                return ui.screen().contains("No longer in the list");
            });
        }
    }
}
