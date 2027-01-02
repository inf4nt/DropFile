package com.evolution.dropfiletui.screen;

import com.evolution.dropfile.common.dto.ApiBatchOperationResult;
import com.evolution.dropfile.common.dto.ApiConnectionsBrowseGetResponseDTO;
import com.evolution.dropfile.common.dto.ApiConnectionsBrowseLsResponseDTO;
import com.evolution.dropfile.common.dto.ApiDownloadLsDTO;
import com.evolution.dropfiletui.app.TestUi;
import com.evolution.dropfiletui.app.UiContext;
import com.evolution.dropfiletui.daemon.DaemonApi;
import com.evolution.dropfiletui.daemon.TrustedPeer;
import dev.tamboui.tui.event.KeyCode;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;

class BrowseAndDownloadScreenTest {

    private static final Instant TIME = Instant.parse("2027-01-01T10:00:00Z");

    private final List<String> calls = new CopyOnWriteArrayList<>();

    private final List<TrustedPeer> peers = new CopyOnWriteArrayList<>();

    private final List<ApiDownloadLsDTO.Response> downloads = new CopyOnWriteArrayList<>();

    private final DaemonApi daemon = new DaemonApi(null, null) {
        @Override
        public List<TrustedPeer> trustedOut() {
            return new ArrayList<>(peers);
        }

        @Override
        public List<ApiConnectionsBrowseLsResponseDTO> remoteFiles() {
            calls.add("ls");
            return List.of(new ApiConnectionsBrowseLsResponseDTO("id1", "peer", "a.txt", "6B", TIME),
                    new ApiConnectionsBrowseLsResponseDTO("id2", "peer", "b.txt", "6B", TIME));
        }

        @Override
        public ApiConnectionsBrowseGetResponseDTO download(String fileId, String fileName) {
            calls.add("get " + fileId + " " + fileName);
            return new ApiConnectionsBrowseGetResponseDTO("op", "peer", fileId, "/downloads/" + fileId);
        }

        @Override
        public List<ApiDownloadLsDTO.Response> downloads() {
            return new ArrayList<>(downloads);
        }

        @Override
        public ApiBatchOperationResult killDownloads(Collection<String> operations) {
            calls.add("kill " + String.join(",", operations));
            return new ApiBatchOperationResult(Map.of(), List.copyOf(operations), Map.of());
        }
    };

    private Failures failures(UiContext context) {
        return new Failures(context, () -> {
            throw new IllegalStateException("start screen");
        });
    }

    private ApiDownloadLsDTO.Response download(String name, String progress, ApiDownloadLsDTO.Status status) {
        return new ApiDownloadLsDTO.Response("op-" + name, "peer", "id", "/downloads/" + name, progress, null, true,
                status, TIME, TIME);
    }

    @Test
    void withoutAPeerTheFilesAreNotAskedFor() {
        try (TestUi ui = new TestUi(40, 12, context -> new BrowseScreen(context, daemon, failures(context)))) {
            ui.awaitText("There is no connection");
            assertThat(calls).isEmpty();
        }
    }

    @Test
    void oneFileHasAFormForItsNameAndSeveralKeepTheNamesOfThePeer() {
        peers.add(new TrustedPeer("peer", true, List.of()));
        try (TestUi ui = new TestUi(40, 12, context -> new BrowseScreen(context, daemon, failures(context)))) {
            ui.awaitText("b.txt");
            ui.ctrl('n');
            assertThat(ui.screen()).contains("browse get", "File name");
            ui.key(KeyCode.ENTER);
            ui.awaitText("Download started: /downloads/id1");

            ui.ctrl('t');
            ui.ctrl('n');
            ui.awaitText("2 done");

            assertThat(calls).contains("get id1 a.txt", "get id1 null", "get id2 null");
        }
    }

    @Test
    void theStatusHidesRowsAndTheProgressIsSplitIntoColumns() {
        downloads.add(download("done.bin", "4.88KB (100%)", ApiDownloadLsDTO.Status.COMPLETED));
        downloads.add(download("part.bin", "1.40GB/55.50MB (3.88%)", ApiDownloadLsDTO.Status.DOWNLOADING));
        try (TestUi ui = new TestUi(90, 12, context -> new DownloadScreen(context, daemon, failures(context)))) {
            ui.awaitText("part.bin");
            assertThat(ui.screen()).contains("3.88%", "1.40GB", "100%");

            ui.ctrl('l');
            ui.key(KeyCode.DOWN);
            ui.key(KeyCode.DOWN);
            ui.key(KeyCode.ENTER);
            assertThat(ui.screen()).contains("connections download: COMPLETED", "done.bin")
                    .doesNotContain("part.bin");

            ui.ctrl('d');
            assertThat(ui.screen()).contains("Stop these downloads and delete their files?", "are complete are deleted too");
            ui.key(KeyCode.TAB);
            ui.key(KeyCode.ENTER);
            ui.await(() -> calls.contains("kill op-done.bin"));
        }
    }
}
