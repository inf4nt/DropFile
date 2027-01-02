package com.evolution.dropfiletui.text;

import com.evolution.dropfile.common.CommonUtils;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class DisplaySizeTest {

    @Test
    void readsBackTheSizesOfTheDaemon() {
        for (long size : new long[]{0, 1, 1023, 1024, 5 * 1024 * 1024, 3L * 1024 * 1024 * 1024}) {
            assertThat(DisplaySize.bytes(CommonUtils.toDisplaySize(size))).isEqualTo(size);
        }
    }

    @Test
    void whatIsNotASizeIsMinusOne() {
        assertThat(DisplaySize.bytes("many")).isEqualTo(-1);
        assertThat(DisplaySize.bytes(null)).isEqualTo(-1);
    }
}
