package com.evolution.dropfiledaemon.service;

import com.evolution.dropfile.common.io.FileHelper;
import com.evolution.dropfile.store.framework.file.DirectoryProvider;
import com.evolution.dropfiledaemon.configuration.DaemonApplicationProperties;
import net.lingala.zip4j.exception.ZipException;
import net.lingala.zip4j.model.FileHeader;
import net.lingala.zip4j.model.enums.AesKeyStrength;
import net.lingala.zip4j.model.enums.CompressionMethod;
import net.lingala.zip4j.model.enums.EncryptionMethod;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Found by {@code /verify-tests} (2026-12-22): nothing opened an archive {@code StreamingArchiveService}
 * produced and checked its content, so a wrong password, a weakened cipher, a swapped compression method
 * or corrupted bytes would pass every existing test. These tests open the real output with zip4j's own
 * reader ({@code net.lingala.zip4j.ZipFile}) and the JDK's {@code java.util.zip.ZipFile} (central-directory
 * based; {@code java.util.zip.ZipInputStream} rejects a zip4j STORE entry's data descriptor regardless of
 * size, which is unrelated to any of this -- confirmed by hand against zip4j 2.11.5 with files from 52 bytes
 * to 5 GiB).
 */
class StreamingArchiveServiceContentTest {

    private static final String PASSWORD = "correct horse battery staple";

    @TempDir
    private Path tempDir;

    private Path confDir;

    private Path secretsDir;

    private Path seedDir;

    @BeforeEach
    void before() throws IOException {
        confDir = Files.createDirectory(tempDir.resolve("conf"));
        secretsDir = Files.createDirectory(tempDir.resolve("secrets"));
        seedDir = Files.createDirectory(tempDir.resolve("seed"));
    }

    @Test
    void secureZipFile_ShouldEncryptWithAes256AndKeepTheRealContent_WithOnlyTheCorrectPassword() throws Exception {
        StreamingArchiveService underTest = buildService(9, 0);
        Path source = Files.writeString(tempDir.resolve("secret.txt"), "top secret payload", StandardCharsets.UTF_8);
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        underTest.secureZipFile(source, "payload.bin", PASSWORD, out);

        Path archive = Files.write(tempDir.resolve("archive.zip"), out.toByteArray());

        net.lingala.zip4j.ZipFile wrongPasswordReader =
                new net.lingala.zip4j.ZipFile(archive.toFile(), "not the password".toCharArray());
        Path wrongExtractDir = Files.createDirectory(tempDir.resolve("wrong-extract"));
        assertThrows(ZipException.class, () -> wrongPasswordReader.extractAll(wrongExtractDir.toString()));

        net.lingala.zip4j.ZipFile correctPasswordReader = new net.lingala.zip4j.ZipFile(archive.toFile(), PASSWORD.toCharArray());
        assertTrue(correctPasswordReader.isEncrypted());
        FileHeader outerHeader = correctPasswordReader.getFileHeaders().get(0);
        assertEquals("inner.zip", outerHeader.getFileName());
        assertEquals(EncryptionMethod.AES, outerHeader.getEncryptionMethod());
        assertEquals(AesKeyStrength.KEY_STRENGTH_256, outerHeader.getAesExtraDataRecord().getAesKeyStrength());

        Path extractDir = Files.createDirectory(tempDir.resolve("extract"));
        correctPasswordReader.extractAll(extractDir.toString());
        Path innerZip = extractDir.resolve("inner.zip");
        assertTrue(Files.exists(innerZip));

        try (ZipFile innerReader = new ZipFile(innerZip.toFile())) {
            ZipEntry entry = innerReader.entries().nextElement();
            assertEquals("payload.bin", entry.getName());
            try (InputStream is = innerReader.getInputStream(entry)) {
                assertEquals("top secret payload", new String(is.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
    }

    /**
     * Found by a second {@code /verify-tests} pass (2026-12-23): no test reads back the outer envelope's
     * own {@code FileHeader} compression fields, only the inner entries' -- so {@code createOuterZipStream}
     * could be changed to actually compress the outer entry (instead of storing it) without any test
     * noticing. Uses secure level 0 so the inner zip is itself uncompressed and highly repetitive, which
     * makes the outer envelope's own compression level the only thing standing between a small and a large
     * compressed size.
     */
    @Test
    void secureZipFile_ShouldStoreTheOuterEnvelopeWithoutCompression_EvenForAHighlyCompressibleInnerZip() throws Exception {
        StreamingArchiveService underTest = buildService(0, 0);
        Path source = Files.writeString(tempDir.resolve("repetitive.txt"), "R".repeat(100_000), StandardCharsets.UTF_8);
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        underTest.secureZipFile(source, "payload.bin", PASSWORD, out);

        Path archive = Files.write(tempDir.resolve("archive.zip"), out.toByteArray());
        net.lingala.zip4j.ZipFile reader = new net.lingala.zip4j.ZipFile(archive.toFile(), PASSWORD.toCharArray());
        FileHeader outerHeader = reader.getFileHeaders().get(0);

        assertEquals(CompressionMethod.DEFLATE, outerHeader.getAesExtraDataRecord().getCompressionMethod(),
                "the outer envelope's own compression method (behind the AES wrapper) must be DEFLATE");
        // CompressionLevel.NO_COMPRESSION on an already highly-repetitive, uncompressed inner zip must not
        // meaningfully shrink the outer entry; a real DEFLATE level would crush "R" x 100000 to a few bytes.
        assertTrue(outerHeader.getCompressedSize() > 90_000,
                "the outer envelope must be stored, not actually compressed, even though its content is "
                        + "highly repetitive -- got compressed size " + outerHeader.getCompressedSize());
    }

    @Test
    void secureZipDirectory_ShouldApplyTheConfiguredSecureCompressionLevel_NotTheInsecureOne() throws Exception {
        StreamingArchiveService underTest = buildService(9, 0);
        Path shared = Files.createDirectory(tempDir.resolve("shared")).toRealPath();
        String repetitive = "A".repeat(50_000);
        Files.writeString(shared.resolve("data.txt"), repetitive, StandardCharsets.UTF_8);
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        underTest.secureZipDirectory(shared, PASSWORD, out);

        Path archive = Files.write(tempDir.resolve("archive.zip"), out.toByteArray());
        net.lingala.zip4j.ZipFile reader = new net.lingala.zip4j.ZipFile(archive.toFile(), PASSWORD.toCharArray());
        Path extractDir = Files.createDirectory(tempDir.resolve("extract"));
        reader.extractAll(extractDir.toString());

        try (ZipFile innerReader = new ZipFile(extractDir.resolve("inner.zip").toFile())) {
            ZipEntry entry = innerReader.getEntry("shared/data.txt");
            assertEquals(CompressionMethod.DEFLATE.getCode(), entry.getMethod(),
                    "secure level 9 must compress, not use the insecure level (0)");
            assertTrue(entry.getCompressedSize() < repetitive.getBytes(StandardCharsets.UTF_8).length,
                    "a highly repetitive payload must actually shrink under real compression");
        }
    }

    /**
     * Found by a second {@code /verify-tests} pass (2026-12-23): the two branches of
     * {@code createZip4jInnerParams} both set a method and a level, but no test distinguishes "some
     * compression happened" from "the specific configured level was actually passed through" -- a mutant
     * that always used, say, level 1 regardless of the configured level would still pass the existing
     * "smaller than raw" assertion. Compresses the same highly repetitive payload at two different
     * configured levels and asserts the higher level compresses strictly more.
     */
    @Test
    void secureZipDirectory_ShouldCompressMoreAtAHigherConfiguredLevel() throws Exception {
        String repetitive = "L".repeat(200_000);

        int sizeAtLevelOne = compressedInnerEntrySize(buildService(1, 0), repetitive);
        int sizeAtLevelNine = compressedInnerEntrySize(buildService(9, 0), repetitive);

        assertTrue(sizeAtLevelNine < sizeAtLevelOne,
                "level 9 (" + sizeAtLevelNine + " bytes) must compress more than level 1 (" + sizeAtLevelOne + " bytes)");
    }

    private int compressedInnerEntrySize(StreamingArchiveService underTest, String content) throws Exception {
        Path shared = Files.createDirectory(tempDir.resolve("shared-" + System.nanoTime())).toRealPath();
        Files.writeString(shared.resolve("data.txt"), content, StandardCharsets.UTF_8);
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        underTest.secureZipDirectory(shared, PASSWORD, out);

        Path archive = Files.write(tempDir.resolve("archive-" + System.nanoTime() + ".zip"), out.toByteArray());
        net.lingala.zip4j.ZipFile reader = new net.lingala.zip4j.ZipFile(archive.toFile(), PASSWORD.toCharArray());
        Path extractDir = Files.createDirectory(tempDir.resolve("extract-" + System.nanoTime()));
        reader.extractAll(extractDir.toString());

        try (ZipFile innerReader = new ZipFile(extractDir.resolve("inner.zip").toFile())) {
            return (int) innerReader.getEntry(shared.getFileName() + "/data.txt").getCompressedSize();
        }
    }

    @Test
    void insecureZipDirectory_ShouldAlwaysStoreWithoutCompression_RegardlessOfConfiguredLevel() throws Exception {
        StreamingArchiveService underTest = buildService(0, 9);
        Path shared = Files.createDirectory(tempDir.resolve("shared")).toRealPath();
        String repetitive = "B".repeat(50_000);
        Files.writeString(shared.resolve("data.txt"), repetitive, StandardCharsets.UTF_8);
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        underTest.insecureZipDirectory(shared, out);

        Path archive = Files.write(tempDir.resolve("archive.zip"), out.toByteArray());
        try (ZipFile reader = new ZipFile(archive.toFile())) {
            ZipEntry entry = reader.getEntry("shared/data.txt");
            assertEquals(CompressionMethod.STORE.getCode(), entry.getMethod(),
                    "the plain/insecure directory archive must never compress, even with a high insecure level configured");
            assertEquals(repetitive.getBytes(StandardCharsets.UTF_8).length, entry.getCompressedSize());
        }
    }

    @Test
    void insecureCompressedZipDirectory_ShouldApplyTheConfiguredInsecureCompressionLevel() throws Exception {
        StreamingArchiveService underTest = buildService(0, 9);
        Path shared = Files.createDirectory(tempDir.resolve("shared")).toRealPath();
        String repetitive = "C".repeat(50_000);
        Files.writeString(shared.resolve("data.txt"), repetitive, StandardCharsets.UTF_8);
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        underTest.insecureCompressedZipDirectory(shared, out);

        Path archive = Files.write(tempDir.resolve("archive.zip"), out.toByteArray());
        try (ZipFile reader = new ZipFile(archive.toFile())) {
            ZipEntry entry = reader.getEntry("shared/data.txt");
            assertEquals(CompressionMethod.DEFLATE.getCode(), entry.getMethod());
            assertTrue(entry.getCompressedSize() < repetitive.getBytes(StandardCharsets.UTF_8).length);
        }
    }

    @Test
    void writeDirectoryToZip4j_ShouldProduceExactNestedEntryNamesAndBytes_ForANestedTree() throws Exception {
        StreamingArchiveService underTest = buildService(0, 0);
        Path shared = Files.createDirectory(tempDir.resolve("project")).toRealPath();
        Files.writeString(shared.resolve("root.txt"), "root content");
        Path sub = Files.createDirectory(shared.resolve("sub"));
        Files.writeString(sub.resolve("nested.txt"), "nested content");
        Path subSub = Files.createDirectory(sub.resolve("deeper"));
        Files.writeString(subSub.resolve("deepest.txt"), "deepest content");
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        underTest.insecureZipDirectory(shared, out);

        Path archive = Files.write(tempDir.resolve("archive.zip"), out.toByteArray());
        try (ZipFile reader = new ZipFile(archive.toFile())) {
            Map<String, String> actual = new TreeMap<>();
            for (ZipEntry entry : reader.stream().filter(e -> !e.isDirectory()).toList()) {
                try (InputStream is = reader.getInputStream(entry)) {
                    actual.put(entry.getName(), new String(is.readAllBytes(), StandardCharsets.UTF_8));
                }
            }
            assertEquals(
                    Map.of(
                            "project/root.txt", "root content",
                            "project/sub/nested.txt", "nested content",
                            "project/sub/deeper/deepest.txt", "deepest content"
                    ),
                    actual
            );
        }
    }

    /**
     * Found by a third {@code /verify-tests} pass (2026-12-23): {@code createZip4jInnerParams}'s
     * {@code size >= 0} boundary could be weakened to {@code size > 0} without any test noticing, because
     * no existing test publishes a zero-byte file. That boundary decides whether {@code setEntrySize} is
     * called at all for an empty file, which can change the entry's byte layout (data-descriptor vs. a
     * pre-declared size).
     */
    @Test
    void writeDirectoryToZip4j_ShouldPublishAZeroByteFile_WithTheCorrectEntrySize() throws Exception {
        StreamingArchiveService underTest = buildService(0, 0);
        Path shared = Files.createDirectory(tempDir.resolve("shared")).toRealPath();
        Files.createFile(shared.resolve("empty.txt"));
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        underTest.insecureZipDirectory(shared, out);

        Path archive = Files.write(tempDir.resolve("archive.zip"), out.toByteArray());
        try (ZipFile reader = new ZipFile(archive.toFile())) {
            ZipEntry entry = reader.getEntry("shared/empty.txt");
            assertEquals(0, entry.getSize());
            try (InputStream is = reader.getInputStream(entry)) {
                assertArrayEquals(new byte[0], is.readAllBytes());
            }
        }
    }

    @Test
    void getPublishableFiles_ShouldRefuseTheRoot_WhenItLiesInsideASensitiveDirectory() throws Exception {
        StreamingArchiveService underTest = buildService(0, 0);
        // The shared root is itself a subdirectory of the sensitive "conf" directory.
        Path sharedInsideConf = Files.createDirectory(confDir.resolve("shared-by-mistake")).toRealPath();
        Files.writeString(sharedInsideConf.resolve("a.txt"), "a");
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        assertThrows(SecurityException.class, () -> underTest.insecureZipDirectory(sharedInsideConf, out));
    }

    /**
     * Found by a second {@code /verify-tests} pass (2026-12-23): {@code createConfiguredGzipStream}'s
     * {@code Deflater.setLevel(level)} call could be removed without any test noticing, because the only
     * existing gzip test checks the round trip decompresses correctly, which holds at any level.
     */
    @Test
    void insecureCompressedFile_ShouldCompressMoreAtAHigherConfiguredLevel() throws Exception {
        byte[] content = "G".repeat(200_000).getBytes(StandardCharsets.UTF_8);
        Path source = Files.write(tempDir.resolve("repetitive.txt"), content);

        StreamingArchiveService lowLevel = buildService(0, 1);
        ByteArrayOutputStream outLow = new ByteArrayOutputStream();
        lowLevel.insecureCompressedFile(source, outLow);

        StreamingArchiveService highLevel = buildService(0, 9);
        ByteArrayOutputStream outHigh = new ByteArrayOutputStream();
        highLevel.insecureCompressedFile(source, outHigh);

        assertTrue(outHigh.size() < outLow.size(),
                "level 9 (" + outHigh.size() + " bytes) must compress more than level 1 (" + outLow.size() + " bytes)");
    }

    @Test
    void insecureFile_ShouldReturnTheExactSourceBytes() throws Exception {
        StreamingArchiveService underTest = buildService(0, 0);
        byte[] content = "plain file bytes, unmodified".getBytes(StandardCharsets.UTF_8);
        Path source = tempDir.resolve("plain.bin");
        Files.write(source, content);
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        underTest.insecureFile(source, out);

        assertArrayEquals(content, out.toByteArray());
    }

    @Test
    void insecureCompressedFile_ShouldDecompressBackToTheExactSourceBytes() throws Exception {
        StreamingArchiveService underTest = buildService(0, 6);
        byte[] content = "gzip-compressed file bytes, unmodified".repeat(100).getBytes(StandardCharsets.UTF_8);
        Path source = tempDir.resolve("plain.txt");
        Files.write(source, content);
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        underTest.insecureCompressedFile(source, out);

        try (GZIPInputStream gzipIn = new GZIPInputStream(new java.io.ByteArrayInputStream(out.toByteArray()))) {
            assertArrayEquals(content, gzipIn.readAllBytes());
        }
    }

    private StreamingArchiveService buildService(int secureLevel, int insecureLevel) {
        DaemonApplicationProperties properties = mock(DaemonApplicationProperties.class);
        ReflectionTestUtils.setField(properties, "daemonQuickShareSecureCompressLevel", secureLevel);
        ReflectionTestUtils.setField(properties, "daemonQuickShareInsecureCompressLevel", insecureLevel);

        SafePathResolverHelper safePathResolverHelper = new SafePathResolverHelper(
                directoryProvider(confDir),
                directoryProvider(secretsDir),
                directoryProvider(seedDir)
        );
        return new StreamingArchiveService(new FileHelper(), properties, safePathResolverHelper);
    }

    private DirectoryProvider directoryProvider(Path directory) {
        DirectoryProvider provider = mock(DirectoryProvider.class);
        when(provider.getDirectoryPath()).thenReturn(directory);
        return provider;
    }
}
