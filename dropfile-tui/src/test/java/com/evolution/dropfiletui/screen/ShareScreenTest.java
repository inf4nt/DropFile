package com.evolution.dropfiletui.screen;

import com.evolution.dropfile.common.dto.ApiBatchOperationResult;
import com.evolution.dropfile.common.dto.ApiConnectionsShareLsResponseDTO;
import com.evolution.dropfiletui.app.TestUi;
import com.evolution.dropfiletui.daemon.DaemonApi;
import com.evolution.dropfiletui.daemon.DaemonException;
import com.evolution.dropfiletui.file.LocalFiles;
import dev.tamboui.tui.event.KeyCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

class ShareScreenTest {

    @TempDir
    Path folder;

    private final List<ApiConnectionsShareLsResponseDTO> rows = new CopyOnWriteArrayList<>();

    private final List<String> calls = new CopyOnWriteArrayList<>();

    private final CountDownLatch hashing = new CountDownLatch(1);

    private volatile DaemonException failure;

    private final DaemonApi daemon = new DaemonApi(null, null) {
        @Override
        public List<ApiConnectionsShareLsResponseDTO> shares() {
            return new ArrayList<>(rows);
        }

        @Override
        public void share(Path file, String alias, Long timeoutMillis) throws DaemonException {
            calls.add("add " + file.getFileName() + " " + alias + " " + timeoutMillis);
            try {
                hashing.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            if (failure != null) {
                throw failure;
            }
        }

        @Override
        public ApiBatchOperationResult removeShares(Collection<String> ids) {
            calls.add("rm " + String.join(",", ids));
            rows.removeIf(row -> row.id().equals("id1"));
            return new ApiBatchOperationResult(Map.of("id1", "id1"), List.of("id2"), Map.of());
        }

        @Override
        public void removeAllShares() {
            calls.add("rm-all");
            rows.clear();
        }
    };

    private ShareAdds adds;

    private ApiConnectionsShareLsResponseDTO row(String id, String alias) {
        return new ApiConnectionsShareLsResponseDTO(id, alias, "/tmp/" + alias, "/tmp/" + alias, "abc", "2.00KB",
                true, Instant.parse("2027-01-01T0" + id.charAt(2) + ":00:00Z"));
    }

    private TestUi start() throws IOException {
        Files.writeString(folder.resolve("report.pdf"), "report");
        rows.add(row("id1", "first.txt"));
        rows.add(row("id2", "second.txt"));
        TestUi ui = new TestUi(40, 12, context -> {
            Failures failures = new Failures(context, () -> {
                throw new IllegalStateException("start screen");
            });
            adds = new ShareAdds(context, daemon, failures, java.time.Clock.systemUTC());
            return new ShareScreen(context, daemon, failures, new LocalFiles(folder, false), adds);
        });
        ui.awaitText("second.txt");
        return ui;
    }

    @Test
    void removesTheMarkedRowsAndShowsWhatBecameOfEach() throws IOException {
        try (TestUi ui = start()) {
            ui.key(' ');
            ui.key(' ');
            ui.ctrl('d');
            assertThat(ui.screen()).contains("share rm", "2 in total");
            ui.key(KeyCode.ENTER);
            assertThat(calls).isEmpty();
            ui.ctrl('d');
            ui.key(KeyCode.TAB);
            ui.key(KeyCode.ENTER);

            ui.awaitText("1 done, 1 failed");
            assertThat(ui.screen()).contains("not found", "removed", "Result");
            assertThat(calls).containsExactly("rm id2,id1");
        }
    }

    @Test
    void removeAllTakesEveryRowAndSaysSo() throws IOException {
        try (TestUi ui = start()) {
            ui.ctrl('x');
            ui.key(KeyCode.TAB);
            ui.key(KeyCode.ENTER);
            ui.awaitText("Nothing is shared");
            assertThat(ui.screen()).contains("All shared files removed");
        }
    }

    @Test
    void detailsShowTheValuesAndSayWhenTheRowIsGone() throws IOException {
        try (TestUi ui = start()) {
            ui.key(KeyCode.ENTER);
            assertThat(ui.screen()).contains("connections share: details", "second.txt", "SHA-256");
            rows.clear();
            ui.tick();
            ui.clock.forward(java.time.Duration.ofSeconds(2));
            ui.await(() -> {
                ui.tick();
                return ui.screen().contains("No longer in the list");
            });
            ui.key(KeyCode.ESCAPE);
            assertThat(ui.screen()).contains("Nothing is shared");
        }
    }

    @Test
    void addsTheChosenFileOnlyAfterTheQuestion() throws IOException {
        try (TestUi ui = start()) {
            ui.ctrl('n');
            ui.awaitText("report.pdf");
            ui.key(KeyCode.ENTER);
            assertThat(ui.screen()).contains("share add", "600000", "[ Add ]");

            ui.key(KeyCode.UP);
            for (int i = 0; i < 6; i++) {
                ui.key(KeyCode.BACKSPACE);
            }
            ui.type("abc");
            ui.key(KeyCode.ENTER);
            assertThat(ui.screen()).contains("Timeout must be 1 to 86400000");
            for (int i = 0; i < 3; i++) {
                ui.key(KeyCode.BACKSPACE);
            }
            assertThat(ui.screen()).doesNotContain("Timeout must be");
            ui.key(KeyCode.ENTER);
            assertThat(ui.screen()).contains("Add the file?");
            assertThat(calls).isEmpty();
            ui.key(KeyCode.TAB);
            ui.key(KeyCode.ENTER);

            ui.await(() -> calls.contains("add report.pdf null null"));
            assertThat(ui.screen()).contains("Adding report.pdf, SHA-256");
            assertThat(adds.unfinished()).containsExactly("report.pdf");
            hashing.countDown();
            ui.awaitText("Shared: report.pdf");
        }
    }

    @Test
    void aFailedFileIsSaidAndTheNextOneIsStarted() throws IOException {
        try (TestUi ui = start()) {
            failure = new DaemonException(DaemonException.Kind.REFUSED, "No file found", null);
            adds.add(new ShareAdds.Request(folder.resolve("a.txt"), null, 5L));
            adds.add(new ShareAdds.Request(folder.resolve("b.txt"), null, 5L));
            hashing.countDown();

            ui.awaitText("share add a.txt");
            ui.await(() -> calls.size() == 2);
        }
    }

    @Test
    void aDaemonThatIsGoneDropsTheWaitingFiles() throws IOException {
        try (TestUi ui = start()) {
            failure = new DaemonException(DaemonException.Kind.UNAVAILABLE, "The daemon is not running", null);
            adds.add(new ShareAdds.Request(folder.resolve("a.txt"), null, null));
            adds.add(new ShareAdds.Request(folder.resolve("b.txt"), null, null));
            hashing.countDown();

            ui.awaitText("Not added: a.txt, b.txt");
            assertThat(calls).hasSize(1);
            assertThat(adds.unfinished()).isEmpty();
        }
    }

    @Test
    void leavingWhileAFileIsAddedAsksAndAQuitKeyInTheQuestionQuits() throws IOException {
        try (TestUi ui = start()) {
            ui.unfinished.add("report.pdf");
            ui.ctrl('q');
            assertThat(ui.screen()).contains("Files are still being added", "report.pdf");
            assertThat(ui.quit()).isFalse();
            ui.key(KeyCode.ENTER);
            assertThat(ui.quit()).isFalse();
            ui.ctrl('c');
            ui.ctrl('c');
            assertThat(ui.quit()).isTrue();
        }
    }
}
