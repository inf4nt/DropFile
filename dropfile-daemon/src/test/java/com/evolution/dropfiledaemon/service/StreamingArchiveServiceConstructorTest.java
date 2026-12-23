package com.evolution.dropfiledaemon.service;

import com.evolution.dropfile.common.io.FileHelper;
import com.evolution.dropfiledaemon.configuration.DaemonApplicationProperties;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;

/**
 * Found by {@code /verify-tests} (2026-12-22): {@code getCompressLevel}'s boundaries (-1 means 0, 0..9 is
 * accepted as-is, anything else throws) had no test, so the {@code <= 9} check could become {@code < 9},
 * or an out-of-range level could silently become 0 instead of throwing, without any test noticing.
 *
 * <p>{@code getCompressLevel} also checks {@code compressLevel == null}, but
 * {@code DaemonApplicationProperties.daemonQuickShareSecureCompressLevel} is a primitive {@code int}, which
 * can never be null through the real constructor -- that branch is not tested here for the same reason the
 * similarly unreachable {@code buildZipEntryPath} branches were left untested (see
 * {@code StreamingArchiveServiceZipEntryNameTest}'s history, audit 9.2).
 */
class StreamingArchiveServiceConstructorTest {

    @Test
    void constructor_ShouldAcceptMinusOne_AsLevelZero() {
        assertDoesNotThrow(() -> buildService(-1));
    }

    @Test
    void constructor_ShouldAcceptEveryLevelFromZeroToNine() {
        for (int level = 0; level <= 9; level++) {
            int currentLevel = level;
            assertDoesNotThrow(() -> buildService(currentLevel), "level " + currentLevel + " must be accepted");
        }
    }

    @Test
    void constructor_ShouldRejectTen() {
        assertThrows(IllegalArgumentException.class, () -> buildService(10));
    }

    @Test
    void constructor_ShouldRejectMinusTwo() {
        assertThrows(IllegalArgumentException.class, () -> buildService(-2));
    }

    private StreamingArchiveService buildService(int level) {
        DaemonApplicationProperties properties = mock(DaemonApplicationProperties.class);
        ReflectionTestUtils.setField(properties, "daemonQuickShareSecureCompressLevel", level);
        ReflectionTestUtils.setField(properties, "daemonQuickShareInsecureCompressLevel", 0);

        return new StreamingArchiveService(new FileHelper(), properties, mock(SafePathResolverHelper.class));
    }
}
