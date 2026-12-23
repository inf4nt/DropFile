package com.evolution.dropfiledaemon.service;

import com.evolution.dropfile.common.io.FileHelper;
import com.evolution.dropfile.store.framework.file.DirectoryProvider;
import com.evolution.dropfiledaemon.configuration.DaemonApplicationProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Pins the reasoning behind removing the dead {@code element.equals(".")}/{@code element.equals("..")}
 * checks from {@code buildZipEntryPath} (BACKLOG.md item 12): the checks were never reachable through the
 * method's only caller, because (1) no filesystem ever returns a real directory entry literally named "."
 * or ".." to {@code Files.walk}, and (2) {@code Path.relativize} between a path and its strict descendant
 * -- which {@code realSourceDir}/{@code realFile} always are, by the time {@code buildZipEntryPath} runs --
 * never synthesizes a ".." element either. If either guarantee ever broke, these tests would fail.
 */
class StreamingArchiveServiceDotDotPathTest {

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
    void theOperatingSystem_RefusesToCreateAFileLiterallyNamed_DotDot() {
        Path shared = assertDoesNotThrowCreatingSharedDir();

        // "." and ".." are not creatable directory entries on any supported OS: "." resolves to the
        // directory itself (writing to it fails because it is a directory, not because the name is
        // rejected outright), and ".." resolves to the parent, which already exists as a directory too.
        // Either way, no real walk of `shared` can ever surface a regular file literally named "." or "..".
        assertThrows(IOException.class, () -> Files.writeString(shared.resolve("."), "attempt"));
        assertThrows(IOException.class, () -> Files.writeString(shared.resolve(".."), "attempt"));
    }

    @Test
    void pathRelativize_NeverProducesADotDotElement_WhenTheTargetIsAStrictDescendant() throws IOException {
        Path shared = Files.createDirectory(tempDir.resolve("shared")).toRealPath();
        Path nested = Files.createDirectory(shared.resolve("sub"));
        Path file = Files.writeString(nested.resolve("file.txt"), "content").toRealPath();

        Path relative = shared.relativize(file);

        for (int i = 0; i < relative.getNameCount(); i++) {
            String element = relative.getName(i).toString();
            assertTrue(!element.equals(".") && !element.equals(".."),
                    "Path.relativize produced a \"" + element + "\" element for a strict descendant: " + relative);
        }
    }

    @Test
    void insecureZipDirectory_ShouldStillAcceptFileNames_ThatOnlyLookLikeDotDot() throws Exception {
        // A name that merely contains dots (not equal to "." or "..") must still be published normally --
        // removing the dead checks must not have made buildZipEntryPath reject these by accident.
        // (A name of only dots, e.g. "...", is left out: Windows rejects it at file-creation time for
        // reasons unrelated to this class, so it cannot even be set up as a test fixture there.)
        Path shared = Files.createDirectory(tempDir.resolve("shared")).toRealPath();
        Files.writeString(shared.resolve("a..b"), "dots in the middle");
        Files.writeString(shared.resolve("..b"), "leading dots, not a traversal");
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        underTest.insecureZipDirectory(shared, out);

        Path archive = Files.write(tempDir.resolve("archive.zip"), out.toByteArray());
        try (ZipFile reader = new ZipFile(archive.toFile())) {
            assertEquals("shared/a..b", reader.getEntry("shared/a..b").getName());
            assertEquals("shared/..b", reader.getEntry("shared/..b").getName());
        }
    }

    private Path assertDoesNotThrowCreatingSharedDir() {
        try {
            return Files.createDirectory(tempDir.resolve("shared")).toRealPath();
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    private DirectoryProvider directoryProvider(Path directory) {
        DirectoryProvider provider = mock(DirectoryProvider.class);
        when(provider.getDirectoryPath()).thenReturn(directory);
        return provider;
    }
}
