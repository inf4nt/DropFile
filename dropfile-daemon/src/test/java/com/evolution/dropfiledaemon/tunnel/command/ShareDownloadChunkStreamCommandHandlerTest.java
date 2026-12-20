package com.evolution.dropfiledaemon.tunnel.command;

import com.evolution.dropfile.common.io.FileHelper;
import com.evolution.dropfile.store.share.ShareFile;
import com.evolution.dropfile.store.share.ShareFileStore;
import com.evolution.dropfiledaemon.configuration.DaemonApplicationProperties;
import com.evolution.dropfiledaemon.service.ApiShareFileHelper;
import com.evolution.dropfiledaemon.tunnel.command.dto.ShareDownloadChunkStreamTunnelRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ShareDownloadChunkStreamCommandHandlerTest {

    private static final String ID = "0123456789ab";

    private static final int MAX = 8;

    private static final int MIN = 2;

    @TempDir
    Path tempDir;

    private ShareFileStore shareFileStore;

    private ShareDownloadChunkStreamCommandHandler underTest;

    private Path file;

    @BeforeEach
    void setUp() throws IOException {
        shareFileStore = mock(ShareFileStore.class);
        DaemonApplicationProperties properties = mock(DaemonApplicationProperties.class);
        ReflectionTestUtils.setField(properties, "daemonTunnelServerChunkLimitMax", MAX);
        ReflectionTestUtils.setField(properties, "daemonTunnelServerChunkLimitMin", MIN);
        underTest = new ShareDownloadChunkStreamCommandHandler(
                new FileHelper(), shareFileStore, new ApiShareFileHelper(), properties
        );

        file = Files.writeString(tempDir.resolve("report.txt"), "0123456789").toRealPath();
        register(shareFileOf(file));
    }

    private ShareFile shareFileOf(Path path) throws IOException {
        return new ShareFile(
                "report.txt", path.toString(), path.toString(), "hash",
                Files.size(path), true, Files.getLastModifiedTime(path).toInstant(), Instant.now()
        );
    }

    private void register(ShareFile shareFile) {
        when(shareFileStore.getRequired(ID)).thenReturn(Map.entry(ID, shareFile));
    }

    private byte[] read(int position, int size) throws Exception {
        try (InputStream stream = underTest.handle(new ShareDownloadChunkStreamTunnelRequest(ID, size, position))) {
            return stream.readAllBytes();
        }
    }

    @Test
    void honestChunkIsRead() throws Exception {
        assertArrayEquals("2345".getBytes(), read(2, 4));
    }

    @Test
    void chunkOfFileChangedAfterSharingIsRejected() throws Exception {
        Files.writeString(file, "0123456789 and more");

        assertThrows(IllegalStateException.class, () -> read(2, 4));
    }

    @Test
    void chunkOfDeletedFileIsRejected() throws Exception {
        Files.delete(file);

        assertThrows(IllegalStateException.class, () -> read(2, 4));
    }

    @Test
    void chunkAboveMaximumIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> read(0, MAX + 1));
    }

    @Test
    void chunkBelowMinimumIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> read(0, MIN - 1));
    }

    @Test
    void positionPastTheEndIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> read(10, 4));
    }

    @Test
    void negativePositionIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> read(-1, 4));
    }
}
