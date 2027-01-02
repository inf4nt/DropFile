package com.evolution.dropfiletui.screen;

import com.evolution.dropfile.common.dto.ApiQuickShareLsResponseDTO;
import com.evolution.dropfiletui.app.TestUi;
import com.evolution.dropfiletui.daemon.DaemonApi;
import com.evolution.dropfiletui.file.LocalFiles;
import dev.tamboui.tui.event.KeyCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;

class QuickShareScreenTest {

    @TempDir
    Path folder;

    private final List<ApiQuickShareLsResponseDTO> rows = new CopyOnWriteArrayList<>();

    private final List<String> calls = new CopyOnWriteArrayList<>();

    private final DaemonApi daemon = new DaemonApi(null, null) {
        @Override
        public List<ApiQuickShareLsResponseDTO> quickShares() {
            return new ArrayList<>(rows);
        }

        @Override
        public ApiQuickShareLsResponseDTO quickShare(Path path, boolean singleUse, boolean secure, String password) {
            calls.add(singleUse + " " + secure + " " + password);
            ApiQuickShareLsResponseDTO row = row(false);
            rows.add(row);
            return row;
        }
    };

    private ApiQuickShareLsResponseDTO row(boolean used) {
        return new ApiQuickShareLsResponseDTO("fakeid000001", "/home/user/notes.txt", "/home/user/notes.txt",
                "4.88KB", "fake-pass-word", "/s/qs/fakeid000001", null,
                List.of("http://192.0.2.10:18181/s/qs/fakeid000001"),
                List.of("http://192.0.2.11:18181/s/qs/fakeid000001"), false, true, true, used, 600_000,
                Instant.parse("2027-01-01T10:10:00Z"), Instant.parse("2027-01-01T10:00:00Z"),
                Instant.parse("2027-01-01T10:00:00Z"));
    }

    private TestUi start(int height) throws IOException {
        Files.writeString(folder.resolve("notes.txt"), "notes");
        TestUi ui = new TestUi(40, height, context -> new QuickShareScreen(context, daemon,
                new Failures(context, () -> {
                    throw new IllegalStateException("start screen");
                }), new LocalFiles(folder, false), java.time.Clock.fixed(Instant.parse("2027-01-01T10:00:19Z"),
                java.time.ZoneOffset.UTC)));
        ui.awaitText("No links");
        return ui;
    }

    private void openForm(TestUi ui) {
        ui.ctrl('n');
        ui.awaitText("notes.txt");
        ui.key(KeyCode.ENTER);
    }

    @Test
    void anEmptyPasswordIsSentAsNoneAndTheNewLinkIsShownWithItsCode() throws IOException {
        try (TestUi ui = start(40)) {
            openForm(ui);
            ui.key(KeyCode.ENTER);

            ui.awaitText("fake-pass-word");
            assertThat(calls).containsExactly("true true null");
            assertThat(ui.screen()).contains("Link 1 of 2, wireless", "9:41", "▄▄▄▄▄▄▄");
            ui.key(KeyCode.TAB);
            assertThat(ui.screen()).contains("Link 2 of 2, ethernet", "may not");
        }
    }

    @Test
    void aTypedPasswordIsSentAsTypedAndNotShownInTheForm() throws IOException {
        try (TestUi ui = start(12)) {
            openForm(ui);
            ui.key(KeyCode.UP);
            ui.type("a b ");
            assertThat(ui.screen()).contains("****").doesNotContain("a b");
            ui.key(KeyCode.ENTER);

            ui.await(() -> !calls.isEmpty());
            assertThat(calls).containsExactly("true true a b ");
        }
    }

    @Test
    void withoutEncryptionThereIsNoPasswordField() throws IOException {
        try (TestUi ui = start(12)) {
            openForm(ui);
            ui.key(KeyCode.UP);
            ui.key(KeyCode.UP);
            ui.key(' ');
            assertThat(ui.screen()).doesNotContain("Password  ", "*");
            ui.key(KeyCode.DOWN);
            ui.key(KeyCode.ENTER);
            ui.await(() -> !calls.isEmpty());
            assertThat(calls).containsExactly("true false null");
        }
    }

    @Test
    void aSmallTerminalSaysWhyThereIsNoCodeAndAUsedLinkHasNone() throws IOException {
        try (TestUi ui = start(12)) {
            openForm(ui);
            ui.key(KeyCode.ENTER);
            ui.awaitText("does not fit");
            assertThat(ui.screen()).contains("31x16").doesNotContain("▄▄▄");

            rows.set(0, row(true));
            ui.ctrl('r');
            ui.key(KeyCode.ESCAPE);
            ui.ctrl('r');
            ui.awaitText("used");
        }
    }
}
