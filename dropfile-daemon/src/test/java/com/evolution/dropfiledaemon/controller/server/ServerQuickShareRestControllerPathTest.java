package com.evolution.dropfiledaemon.controller.server;

import com.evolution.dropfile.store.framework.file.DirectoryProvider;
import com.evolution.dropfile.store.quickshare.QuickShare;
import com.evolution.dropfile.store.quickshare.QuickShareStore;
import com.evolution.dropfile.store.quickshare.RuntimeQuickShareStore;
import com.evolution.dropfiledaemon.configuration.DaemonApplicationProperties;
import com.evolution.dropfiledaemon.service.SafePathResolverHelper;
import com.evolution.dropfiledaemon.service.StreamingArchiveService;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * A quickshare link validates its stored path once, at "add". These tests pin that the path is checked
 * again when the link is opened, and that a download whose path fails the check throws.
 */
class ServerQuickShareRestControllerPathTest {

    private static final String ID = "link1";

    @TempDir
    private Path tempDir;

    private QuickShareStore quickShareStore;

    private ServerQuickShareRestController underTest;

    private Path shared;

    @BeforeEach
    void before() throws IOException {
        DirectoryProvider configProvider = directoryProvider(Files.createDirectory(tempDir.resolve("conf")));
        DirectoryProvider secretsProvider = directoryProvider(Files.createDirectory(tempDir.resolve("secrets")));
        DirectoryProvider seedProvider = directoryProvider(Files.createDirectory(tempDir.resolve("seed")));

        DaemonApplicationProperties properties = mock(DaemonApplicationProperties.class);
        ReflectionTestUtils.setField(properties, "daemonQuickShareSecureAsyncRequestTimeout", Duration.ofSeconds(5));
        ReflectionTestUtils.setField(properties, "daemonQuickShareInsecureCompressEnabled", false);

        quickShareStore = new RuntimeQuickShareStore();
        underTest = new ServerQuickShareRestController(
                properties,
                quickShareStore,
                mock(StreamingArchiveService.class),
                new SafePathResolverHelper(configProvider, secretsProvider, seedProvider)
        );

        shared = Files.writeString(Files.createDirectory(tempDir.resolve("shared")).resolve("report.pdf"), "report")
                .toRealPath();
    }

    @Test
    void download_ShouldConsumeSingleUseLink_WhenPathIsUntouched() {
        save(shared, false, true);

        assertDoesNotThrow(() -> underTest.download(ID, mock(HttpServletResponse.class)));

        assertTrue(stored().expired());
    }

    @Test
    void download_ShouldReject_WhenStoredFileIsNowInsideTheConfigDirectory() throws Exception {
        Path inConfig = Files.writeString(tempDir.resolve("conf").resolve("secret.bin"), "secret").toRealPath();
        save(inConfig, false, true);

        assertThrows(SecurityException.class, () -> underTest.download(ID, mock(HttpServletResponse.class)));

        assertTrue(stored().expired());
    }

    @Test
    void download_ShouldReject_WhenStoredDirectoryIsNowAFile() {
        save(shared, true, true);

        assertThrows(IllegalStateException.class, () -> underTest.download(ID, mock(HttpServletResponse.class)));

        assertTrue(stored().expired());
    }

    @Test
    void download_ShouldKeepMultiUseLink_WhenPathIsUntouched() {
        save(shared, false, false);

        assertDoesNotThrow(() -> underTest.download(ID, mock(HttpServletResponse.class)));

        assertFalse(stored().expired());
    }

    @Test
    void download_ShouldReject_WhenFileWasDeleted() throws Exception {
        save(shared, false, true);
        Files.delete(shared);

        assertThrows(RuntimeException.class, () -> underTest.download(ID, mock(HttpServletResponse.class)));

        assertTrue(stored().expired());
    }

    private void save(Path realPath, boolean directory, boolean singleUse) {
        Instant now = Instant.now();
        quickShareStore.save(ID, () -> new QuickShare(
                realPath.toString(),
                realPath.toString(),
                null,
                directory,
                singleUse,
                false,
                false,
                Duration.ofMinutes(10),
                now,
                now
        ));
    }

    private QuickShare stored() {
        return quickShareStore.getRequired(ID).getValue();
    }

    private DirectoryProvider directoryProvider(Path directory) {
        DirectoryProvider provider = mock(DirectoryProvider.class);
        when(provider.getDirectoryPath()).thenReturn(directory);
        return provider;
    }
}
