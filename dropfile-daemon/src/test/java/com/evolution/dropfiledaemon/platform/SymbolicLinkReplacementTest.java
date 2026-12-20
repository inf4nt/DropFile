package com.evolution.dropfiledaemon.platform;

import com.evolution.dropfile.common.io.FileHelper;
import com.evolution.dropfile.store.framework.file.DirectoryProvider;
import com.evolution.dropfile.store.quickshare.QuickShare;
import com.evolution.dropfile.store.quickshare.QuickShareStore;
import com.evolution.dropfile.store.quickshare.RuntimeQuickShareStore;
import com.evolution.dropfile.store.share.ShareFile;
import com.evolution.dropfiledaemon.configuration.DaemonApplicationProperties;
import com.evolution.dropfiledaemon.controller.server.ServerQuickShareRestController;
import com.evolution.dropfiledaemon.service.ApiShareFileHelper;
import com.evolution.dropfiledaemon.service.SafePathResolverHelper;
import com.evolution.dropfiledaemon.service.StreamingArchiveService;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Every test here replaces a shared file, or a directory above it, with a symbolic link and checks that the
 * daemon refuses to follow it.
 * <p>
 * These are the only tests of the project that need a platform feature: the test has to be able to create a
 * symbolic link. On Linux and macOS it always can. On Windows it needs the "Developer Mode" setting or an
 * elevated process, and without it each test is skipped (it shows as aborted, not as failed). CI runs on Linux,
 * so there they always run. To run them on Windows without the setting, run the build in a Linux container.
 * <p>
 * The tests that do not need a link stay next to the code they test, so they run everywhere.
 */
class SymbolicLinkReplacementTest {

    private static final String ID = "link1";

    @TempDir
    private Path tempDir;

    private QuickShareStore quickShareStore;

    private ServerQuickShareRestController quickShareController;

    private StreamingArchiveService streamingArchiveService;

    private SafePathResolverHelper safePathResolverHelper;

    private final ApiShareFileHelper apiShareFileHelper = new ApiShareFileHelper();

    private final FileHelper fileHelper = new FileHelper();

    private Path shared;

    @BeforeEach
    void before() throws IOException {
        DirectoryProvider configProvider = directoryProvider(Files.createDirectory(tempDir.resolve("conf")));
        DirectoryProvider secretsProvider = directoryProvider(Files.createDirectory(tempDir.resolve("secrets")));
        DirectoryProvider seedProvider = directoryProvider(Files.createDirectory(tempDir.resolve("seed")));
        safePathResolverHelper = new SafePathResolverHelper(configProvider, secretsProvider, seedProvider);

        DaemonApplicationProperties properties = mock(DaemonApplicationProperties.class);
        ReflectionTestUtils.setField(properties, "daemonQuickShareSecureAsyncRequestTimeout", Duration.ofSeconds(5));
        ReflectionTestUtils.setField(properties, "daemonQuickShareInsecureCompressEnabled", false);
        ReflectionTestUtils.setField(properties, "daemonQuickShareSecureCompressLevel", 1);
        ReflectionTestUtils.setField(properties, "daemonQuickShareInsecureCompressLevel", 1);

        streamingArchiveService = new StreamingArchiveService(fileHelper, properties, safePathResolverHelper);
        quickShareStore = new RuntimeQuickShareStore();
        quickShareController = new ServerQuickShareRestController(
                properties,
                quickShareStore,
                mock(StreamingArchiveService.class),
                safePathResolverHelper
        );

        shared = Files.writeString(Files.createDirectory(tempDir.resolve("shared")).resolve("report.pdf"), "report")
                .toRealPath();
    }

    // FileHelper

    @Test
    void fileHelper_readStream_ShouldThrowException_WhenPathIsASymlink() throws Exception {
        Path target = Files.writeString(tempDir.resolve("target.txt"), "1234567890");
        Path link = tempDir.resolve("link.txt");
        symlinkOrSkip(link, target);

        assertThrows(IOException.class, () -> fileHelper.readStream(link, 0, 4));
    }

    // ApiShareFileHelper

    @Test
    void apiShareFileHelper_isAccessible_ShouldBeFalse_WhenFileWasReplacedBySymlinkWithSameSizeAndTime() throws IOException {
        Path file = Files.writeString(tempDir.resolve("report.txt"), "content");
        Path foreign = Files.writeString(tempDir.resolve("foreign.txt"), "content");
        Files.setLastModifiedTime(foreign, Files.getLastModifiedTime(file));
        ShareFile shareFile = shareFileOf(file);

        Files.delete(file);
        symlinkOrSkip(file, foreign);

        assertFalse(apiShareFileHelper.isAccessible(shareFile));
    }

    // SafePathResolverHelper

    @Test
    void validateStoredRealPath_ShouldThrowSecurityException_WhenFileWasReplacedBySymlink() throws Exception {
        Path target = Files.writeString(tempDir.resolve("private.bin"), "private").toRealPath();
        Files.delete(shared);
        symlinkOrSkip(shared, target);

        assertThrows(SecurityException.class, () -> safePathResolverHelper.validateStoredRealPath(shared));
    }

    @Test
    void validateStoredRealPath_ShouldThrowSecurityException_WhenDirectoryAboveWasReplacedBySymlink() throws Exception {
        Path sharedDir = shared.getParent();
        Path otherDir = Files.createDirectory(tempDir.resolve("other")).toRealPath();
        Files.writeString(otherDir.resolve("report.pdf"), "content");
        Files.delete(shared);
        Files.delete(sharedDir);
        symlinkOrSkip(sharedDir, otherDir);

        assertThrows(SecurityException.class, () -> safePathResolverHelper.validateStoredRealPath(shared));
    }

    // ServerQuickShareRestController

    @Test
    void quickShareDownload_ShouldReject_WhenFileWasReplacedBySymlink() throws Exception {
        Path target = Files.writeString(tempDir.resolve("private.bin"), "private").toRealPath();
        saveQuickShare(shared, true);
        Files.delete(shared);
        symlinkOrSkip(shared, target);

        assertThrows(SecurityException.class, () -> quickShareController.download(ID, mock(HttpServletResponse.class)));

        assertTrue(storedQuickShare().expired());
    }

    @Test
    void quickShareDownload_ShouldReject_WhenDirectoryAboveWasReplacedBySymlink() throws Exception {
        Path sharedDir = shared.getParent();
        Path otherDir = Files.createDirectory(tempDir.resolve("other")).toRealPath();
        Files.writeString(otherDir.resolve("report.pdf"), "private");
        saveQuickShare(shared, true);
        Files.delete(shared);
        Files.delete(sharedDir);
        symlinkOrSkip(sharedDir, otherDir);

        assertThrows(SecurityException.class, () -> quickShareController.download(ID, mock(HttpServletResponse.class)));

        assertTrue(storedQuickShare().expired());
    }

    @Test
    void quickShareDownload_ShouldReject_WhenFileOfMultiUseLinkWasReplacedBySymlink() throws Exception {
        Path target = Files.writeString(tempDir.resolve("private.bin"), "private").toRealPath();
        saveQuickShare(shared, false);
        Files.delete(shared);
        symlinkOrSkip(shared, target);

        assertThrows(SecurityException.class, () -> quickShareController.download(ID, mock(HttpServletResponse.class)));

        assertFalse(storedQuickShare().expired());
    }

    // StreamingArchiveService

    @Test
    void insecureZipDirectory_ShouldThrowSecurityException_WhenRootWasReplacedBySymlink() throws Exception {
        Path docs = Files.createDirectory(tempDir.resolve("docs")).toRealPath();
        Path other = Files.createDirectory(tempDir.resolve("other")).toRealPath();
        Files.writeString(other.resolve("private.txt"), "private");
        Files.delete(docs);
        symlinkOrSkip(docs, other);
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        assertThrows(SecurityException.class, () -> streamingArchiveService.insecureZipDirectory(docs, out));

        assertEquals(0, out.size());
    }

    @Test
    void secureZipDirectory_ShouldThrowSecurityException_WhenRootWasReplacedBySymlink() throws Exception {
        Path docs = Files.createDirectory(tempDir.resolve("docs")).toRealPath();
        Path other = Files.createDirectory(tempDir.resolve("other")).toRealPath();
        Files.writeString(other.resolve("private.txt"), "private");
        Files.delete(docs);
        symlinkOrSkip(docs, other);

        assertThrows(
                SecurityException.class,
                () -> streamingArchiveService.secureZipDirectory(docs, "password", new ByteArrayOutputStream())
        );
    }

    private ShareFile shareFileOf(Path file) throws IOException {
        Path realPath = file.toRealPath();
        return new ShareFile(
                "report.txt",
                realPath.toString(),
                realPath.toString(),
                "hash",
                Files.size(realPath),
                true,
                Files.getLastModifiedTime(realPath).toInstant(),
                Instant.now()
        );
    }

    private void saveQuickShare(Path realPath, boolean singleUse) {
        Instant now = Instant.now();
        quickShareStore.save(ID, () -> new QuickShare(
                realPath.toString(),
                realPath.toString(),
                null,
                false,
                singleUse,
                false,
                false,
                Duration.ofMinutes(10),
                now,
                now
        ));
    }

    private QuickShare storedQuickShare() {
        return quickShareStore.getRequired(ID).getValue();
    }

    private void symlinkOrSkip(Path link, Path target) {
        try {
            Files.createSymbolicLink(link, target);
        } catch (UnsupportedOperationException | IOException | SecurityException e) {
            assumeTrue(false, "Symbolic links cannot be created here: " + e);
        }
    }

    private DirectoryProvider directoryProvider(Path directory) {
        DirectoryProvider provider = mock(DirectoryProvider.class);
        when(provider.getDirectoryPath()).thenReturn(directory);
        return provider;
    }
}
