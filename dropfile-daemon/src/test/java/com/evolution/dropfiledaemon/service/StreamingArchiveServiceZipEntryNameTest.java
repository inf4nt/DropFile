package com.evolution.dropfiledaemon.service;

import com.evolution.dropfile.common.io.FileHelper;
import com.evolution.dropfile.store.framework.file.DirectoryProvider;
import com.evolution.dropfiledaemon.configuration.DaemonApplicationProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * AUDIT.md 9.2: on Linux/macOS a backslash is an ordinary filename character. A file whose name
 * contains backslashes forming a ".." sequence must not turn into a zip entry that climbs out of the
 * archive (reproduced over the real quickshare pipeline with a two-user Docker harness, 2026-12-22).
 *
 * <p>This exercises {@code buildZipEntryPath}'s backslash check ({@code indexOf('\\') >= 0}), not a
 * literal {@code "."}/{@code ".."} check: the attack file name below is one single {@code Path} element
 * on Linux/macOS (a backslash is not a separator there), and that whole string is never literally equal
 * to {@code "."} or {@code ".."}. See {@code StreamingArchiveServiceDotDotPathTest} and BACKLOG.md item 12
 * for why a literal {@code "."}/{@code ".."} check was removed from {@code buildZipEntryPath} instead of
 * ever being tested here.
 *
 * <p>Skips itself on Windows, where a backslash is a real separator, so this scenario cannot arise.
 * Candidate to move into the e2e module (BACKLOG.md, item 1) so it runs unconditionally on Linux,
 * instead of skipping on every Windows dev machine and in local {@code mvn clean verify}.
 */
class StreamingArchiveServiceZipEntryNameTest {

    @TempDir
    private Path tempDir;

    private StreamingArchiveService underTest;

    @BeforeEach
    void before() throws IOException {
        DaemonApplicationProperties properties = mock(DaemonApplicationProperties.class);
        ReflectionTestUtils.setField(properties, "daemonQuickShareSecureCompressLevel", 1);
        ReflectionTestUtils.setField(properties, "daemonQuickShareInsecureCompressLevel", 1);

        SafePathResolverHelper safePathResolverHelper = new SafePathResolverHelper(
                directoryProvider(Files.createDirectory(tempDir.resolve("conf"))),
                directoryProvider(Files.createDirectory(tempDir.resolve("secrets"))),
                directoryProvider(Files.createDirectory(tempDir.resolve("seed")))
        );
        underTest = new StreamingArchiveService(new FileHelper(), properties, safePathResolverHelper);
    }

    @Test
    void insecureZipDirectory_ShouldRefuseTheFile_WhenItsNameTurnsIntoATraversingZipEntry() throws Exception {
        Path shared = Files.createDirectory(tempDir.resolve("shared")).toRealPath();
        planBackslashTraversalFileOrSkip(shared);
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        assertThrows(SecurityException.class, () -> underTest.insecureZipDirectory(shared, out));
    }

    @Test
    void secureZipDirectory_ShouldRefuseTheFile_WhenItsNameTurnsIntoATraversingZipEntry() throws Exception {
        Path shared = Files.createDirectory(tempDir.resolve("shared")).toRealPath();
        planBackslashTraversalFileOrSkip(shared);
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        assertThrows(SecurityException.class, () -> underTest.secureZipDirectory(shared, "password", out));
    }

    private void planBackslashTraversalFileOrSkip(Path shared) throws IOException {
        // A backslash is a real path separator on Windows, so the string below would not create one
        // file with a literal backslash in its name there -- it would resolve as several real path
        // segments instead, which is a different (and not vulnerable) scenario. The finding is
        // Linux/macOS-only for exactly this reason.
        assumeTrue(File.separatorChar != '\\',
                "A backslash is a path separator on this platform, not an ordinary filename character");
        try {
            Files.writeString(shared.resolve("notes\\..\\..\\..\\.bashrc"), "malicious");
        } catch (InvalidPathException e) {
            assumeTrue(false, "A filename with backslashes cannot be created here: " + e);
        }
    }

    private DirectoryProvider directoryProvider(Path directory) {
        DirectoryProvider provider = mock(DirectoryProvider.class);
        when(provider.getDirectoryPath()).thenReturn(directory);
        return provider;
    }
}
