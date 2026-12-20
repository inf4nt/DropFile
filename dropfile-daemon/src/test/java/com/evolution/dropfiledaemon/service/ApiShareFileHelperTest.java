package com.evolution.dropfiledaemon.service;

import com.evolution.dropfile.store.share.ShareFile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class ApiShareFileHelperTest {

    private final ApiShareFileHelper underTest = new ApiShareFileHelper();

    @TempDir
    Path tempDir;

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

    @Test
    void untouchedFileIsAccessible() throws IOException {
        Path file = Files.writeString(tempDir.resolve("report.txt"), "content");

        assertTrue(underTest.isAccessible(shareFileOf(file)));
    }

    @Test
    void notAccessibleFlagWins() throws IOException {
        Path file = Files.writeString(tempDir.resolve("report.txt"), "content");

        assertFalse(underTest.isAccessible(shareFileOf(file).withAccessible(false)));
    }

    @Test
    void deletedFileIsNotAccessible() throws IOException {
        Path file = Files.writeString(tempDir.resolve("report.txt"), "content");
        ShareFile shareFile = shareFileOf(file);

        Files.delete(file);

        assertFalse(underTest.isAccessible(shareFile));
    }

    @Test
    void changedSizeIsNotAccessible() throws IOException {
        Path file = Files.writeString(tempDir.resolve("report.txt"), "content");
        ShareFile shareFile = shareFileOf(file);

        Files.writeString(file, "content that is longer");

        assertFalse(underTest.isAccessible(shareFile));
    }

    @Test
    void changedModificationTimeIsNotAccessible() throws IOException {
        Path file = Files.writeString(tempDir.resolve("report.txt"), "content");
        ShareFile shareFile = shareFileOf(file);

        Files.setLastModifiedTime(file, FileTime.from(Instant.now().plusSeconds(60)));

        assertFalse(underTest.isAccessible(shareFile));
    }

    @Test
    void fileReplacedBySymlinkIsNotAccessibleEvenIfTheTargetHasTheSameSizeAndTime() throws IOException {
        Path file = Files.writeString(tempDir.resolve("report.txt"), "content");
        Path foreign = Files.writeString(tempDir.resolve("foreign.txt"), "content");
        Files.setLastModifiedTime(foreign, Files.getLastModifiedTime(file));
        ShareFile shareFile = shareFileOf(file);

        Files.delete(file);
        createSymlinkOrSkip(file, foreign);

        assertFalse(underTest.isAccessible(shareFile));
    }

    private void createSymlinkOrSkip(Path link, Path target) {
        try {
            Files.createSymbolicLink(link, target);
        } catch (UnsupportedOperationException | IOException | SecurityException e) {
            assumeTrue(false, "Symbolic links cannot be created here: " + e);
        }
    }
}
