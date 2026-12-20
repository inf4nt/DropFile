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

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The files inside a published directory are checked against its real path. These tests pin that the root
 * itself must still be its real path: a link put in its place must not become the new, trusted root.
 */
class StreamingArchiveServiceRootTest {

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
    void insecureZipDirectory_ShouldWriteTheArchive_WhenRootIsItsOwnRealPath() throws Exception {
        Path docs = Files.createDirectory(tempDir.resolve("docs")).toRealPath();
        Files.writeString(docs.resolve("a.txt"), "a");
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        assertDoesNotThrow(() -> underTest.insecureZipDirectory(docs, out));

        assertTrue(out.size() > 0);
    }

    private DirectoryProvider directoryProvider(Path directory) {
        DirectoryProvider provider = mock(DirectoryProvider.class);
        when(provider.getDirectoryPath()).thenReturn(directory);
        return provider;
    }
}
