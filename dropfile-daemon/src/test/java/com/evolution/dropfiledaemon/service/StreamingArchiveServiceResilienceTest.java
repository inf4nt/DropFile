package com.evolution.dropfiledaemon.service;

import com.evolution.dropfile.common.io.FileHelper;
import com.evolution.dropfile.store.framework.file.DirectoryProvider;
import com.evolution.dropfiledaemon.configuration.DaemonApplicationProperties;
import net.lingala.zip4j.exception.ZipException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Found by {@code /verify-tests} (2026-12-22): {@code secureZipFile}, {@code secureZipDirectory} and
 * {@code insecureCompressedFile} each deliberately skip try-with-resources ("INTENTIONAL DESIGN" in the
 * source) so that a transfer failure leaves the archive/gzip stream unfinished rather than writing a
 * central directory or gzip trailer over partial data -- nothing tested that this actually holds. These
 * tests force a failure mid-transfer and check that what was written so far does not parse as a complete
 * archive. They also pin that the caller's own stream is never closed by the library, and that a wrong
 * path type (file where a directory is expected, or the reverse) throws before writing anything.
 *
 * <p>A second {@code /verify-tests} pass (2026-12-23) proposed a further test with a destination that
 * fails exactly once and then recovers, to distinguish "no try-with-resources" from a try/finally that
 * attempts cleanup on error. That test was tried and found to fail against the real, unmodified code too:
 * a one-time failure is swallowed somewhere below this class (JDK/zip4j), so {@code secureZipFile} and
 * {@code secureZipDirectory} return normally with no indication anything went wrong. This is a real
 * production gap, not a test artifact -- tracked as {@code AUDIT.md} 9.3, not pinned here with a test
 * that would simply document a known-broken guarantee while it stays unfixed.
 */
class StreamingArchiveServiceResilienceTest {

    private static final String PASSWORD = "correct horse battery staple";

    @TempDir
    private Path tempDir;

    private StreamingArchiveService underTest;

    @BeforeEach
    void before() throws IOException {
        DaemonApplicationProperties properties = mock(DaemonApplicationProperties.class);
        ReflectionTestUtils.setField(properties, "daemonQuickShareSecureCompressLevel", 0);
        ReflectionTestUtils.setField(properties, "daemonQuickShareInsecureCompressLevel", 0);

        SafePathResolverHelper safePathResolverHelper = new SafePathResolverHelper(
                directoryProvider(Files.createDirectory(tempDir.resolve("conf"))),
                directoryProvider(Files.createDirectory(tempDir.resolve("secrets"))),
                directoryProvider(Files.createDirectory(tempDir.resolve("seed")))
        );
        underTest = new StreamingArchiveService(new FileHelper(), properties, safePathResolverHelper);
    }

    @Test
    void secureZipFile_ShouldLeaveNoValidArchive_WhenTheTransferFailsMidway() throws IOException {
        Path source = Files.writeString(tempDir.resolve("big.txt"), "x".repeat(200_000));
        FailingAfterNBytesOutputStream failing = new FailingAfterNBytesOutputStream(500);

        assertThrows(IOException.class, () -> underTest.secureZipFile(source, "payload.bin", PASSWORD, failing));

        Path partial = Files.write(tempDir.resolve("partial.zip"), failing.capturedBytes());
        assertThrows(ZipException.class, () -> new net.lingala.zip4j.ZipFile(partial.toFile(), PASSWORD.toCharArray()).getFileHeaders(),
                "a failed transfer must not leave a readable central directory behind");
    }

    @Test
    void secureZipDirectory_ShouldLeaveNoValidArchive_WhenTheTransferFailsMidway() throws IOException {
        Path shared = Files.createDirectory(tempDir.resolve("shared")).toRealPath();
        Files.writeString(shared.resolve("big.txt"), "y".repeat(200_000));
        FailingAfterNBytesOutputStream failing = new FailingAfterNBytesOutputStream(500);

        assertThrows(IOException.class, () -> underTest.secureZipDirectory(shared, PASSWORD, failing));

        Path partial = Files.write(tempDir.resolve("partial.zip"), failing.capturedBytes());
        assertThrows(ZipException.class, () -> new net.lingala.zip4j.ZipFile(partial.toFile(), PASSWORD.toCharArray()).getFileHeaders(),
                "a failed transfer must not leave a readable central directory behind");
    }

    @Test
    void insecureZipDirectory_ShouldLeaveNoValidArchive_WhenTheTransferFailsMidway() throws IOException {
        Path shared = Files.createDirectory(tempDir.resolve("shared")).toRealPath();
        Files.writeString(shared.resolve("big.txt"), "z".repeat(200_000));
        FailingAfterNBytesOutputStream failing = new FailingAfterNBytesOutputStream(100);

        assertThrows(IOException.class, () -> underTest.insecureZipDirectory(shared, failing));

        Path partial = Files.write(tempDir.resolve("partial.zip"), failing.capturedBytes());
        assertThrows(java.util.zip.ZipException.class, () -> {
            try (ZipFile zf = new ZipFile(partial.toFile())) {
                zf.size();
            }
        }, "a failed transfer must not leave a readable central directory behind");
    }

    @Test
    void insecureCompressedFile_ShouldLeaveATruncatedGzipStream_WhenTheTransferFailsMidway() throws IOException {
        byte[] content = "w".repeat(200_000).getBytes(StandardCharsets.UTF_8);
        Path source = Files.write(tempDir.resolve("big.txt"), content);
        FailingAfterNBytesOutputStream failing = new FailingAfterNBytesOutputStream(50);

        assertThrows(IOException.class, () -> underTest.insecureCompressedFile(source, failing));

        assertThrows(IOException.class, () -> {
            try (GZIPInputStream gzipIn = new GZIPInputStream(new ByteArrayInputStream(failing.capturedBytes()))) {
                gzipIn.readAllBytes();
            }
        }, "a failed transfer must not leave a gzip stream that decompresses cleanly to completion");
    }

    @Test
    void insecureZipDirectory_ShouldNeverCloseTheCallersStream_OnSuccess() throws IOException {
        Path shared = Files.createDirectory(tempDir.resolve("shared")).toRealPath();
        Files.writeString(shared.resolve("a.txt"), "a");
        NonClosingTrackingOutputStream tracking = new NonClosingTrackingOutputStream();

        underTest.insecureZipDirectory(shared, tracking);

        assertFalse(tracking.closed, "the library must never close the stream the caller owns");
        assertTrue(tracking.toByteArray().length > 0);
    }

    /**
     * BACKLOG.md item 13: a fourth {@code /verify-tests} pass found that removing
     * {@code outputStream.flush()} in {@code insecureFile} survives every existing test, because every
     * test sink was a {@code ByteArrayOutputStream}, whose {@code flush()} is a no-op. The call is kept
     * (not dead code, unlike the removed `.`/`..` checks in item 12): {@code insecureFile} treats
     * {@code fileHelper.transferTo} as a black box and must not rely on it happening to flush the stream
     * internally as a side effect of closing its own transfer channel -- that is an implementation detail
     * of a sibling method, not a contract, and could change silently. This test pins the observable
     * guarantee at {@code insecureFile}'s own boundary, independent of how {@code transferTo} is implemented.
     */
    @Test
    void insecureFile_ShouldFlushTheCallersStream_OnSuccess() throws IOException {
        Path source = Files.writeString(tempDir.resolve("a-file.txt"), "content");
        FlushTrackingOutputStream tracking = new FlushTrackingOutputStream();

        underTest.insecureFile(source, tracking);

        assertTrue(tracking.flushed, "insecureFile must flush the caller's stream before returning");
    }

    @Test
    void insecureFile_ShouldThrowAndWriteNothing_WhenGivenADirectoryInsteadOfAFile() throws IOException {
        Path directory = Files.createDirectory(tempDir.resolve("a-directory"));
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        assertThrows(IllegalArgumentException.class, () -> underTest.insecureFile(directory, out));

        assertEquals(0, out.size());
    }

    @Test
    void insecureZipDirectory_ShouldThrowAndWriteNothing_WhenGivenAFileInsteadOfADirectory() throws IOException {
        Path file = Files.writeString(tempDir.resolve("a-file.txt"), "content");
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        assertThrows(IllegalArgumentException.class, () -> underTest.insecureZipDirectory(file, out));

        assertEquals(0, out.size());
    }

    private DirectoryProvider directoryProvider(Path directory) {
        DirectoryProvider provider = mock(DirectoryProvider.class);
        when(provider.getDirectoryPath()).thenReturn(directory);
        return provider;
    }

    private static final class FailingAfterNBytesOutputStream extends OutputStream {

        private final ByteArrayOutputStream captured = new ByteArrayOutputStream();

        private final int failAfterBytes;

        private int written = 0;

        FailingAfterNBytesOutputStream(int failAfterBytes) {
            this.failAfterBytes = failAfterBytes;
        }

        @Override
        public void write(int b) throws IOException {
            if (written >= failAfterBytes) {
                throw new IOException("Simulated transfer failure after " + failAfterBytes + " bytes");
            }
            captured.write(b);
            written++;
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            for (int i = 0; i < len; i++) {
                write(b[off + i]);
            }
        }

        byte[] capturedBytes() {
            return captured.toByteArray();
        }
    }

    private static final class NonClosingTrackingOutputStream extends ByteArrayOutputStream {

        private boolean closed = false;

        @Override
        public void close() throws IOException {
            closed = true;
            super.close();
        }
    }

    private static final class FlushTrackingOutputStream extends ByteArrayOutputStream {

        private boolean flushed = false;

        @Override
        public void flush() throws IOException {
            flushed = true;
            super.flush();
        }
    }
}
