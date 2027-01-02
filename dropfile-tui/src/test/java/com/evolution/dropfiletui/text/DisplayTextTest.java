package com.evolution.dropfiletui.text;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class DisplayTextTest {

    @Test
    void cleanReplacesWhatCouldReachTheTerminal() {
        assertThat(DisplayText.clean("a\u001B[31m\u202Eb\nc\u2028d")).isEqualTo("a�[31m�b�c�d");
        assertThat(DisplayText.clean("x\u200D\uFE0Fy")).isEqualTo("xy");
        assertThat(DisplayText.clean("e\u0301")).isEqualTo("é");
        assertThat(DisplayText.clean(null)).isEmpty();
    }

    @Test
    void widthCountsColumns() {
        assertThat(DisplayText.width("ab")).isEqualTo(2);
        assertThat(DisplayText.width("日本")).isEqualTo(4);
    }

    @Test
    void fitCutsByColumns() {
        assertThat(DisplayText.fitEnd("abcdef", 4)).isEqualTo("abc…");
        assertThat(DisplayText.fitStart("abcdef", 4)).isEqualTo("…def");
        assertThat(DisplayText.fitEnd("abcd", 4)).isEqualTo("abcd");
        assertThat(DisplayText.width(DisplayText.fitEnd("日本語日本語", 6))).isLessThanOrEqualTo(6);
        assertThat(DisplayText.fitMiddle("Annual report (signed).pdf", 20)).endsWith(").pdf").contains("…");
        assertThat(DisplayText.width(DisplayText.fitMiddle("Annual report (signed).pdf", 20))).isEqualTo(20);
    }

    @Test
    void wrapCutsAnywhereAndWrapWordsAtSpaces() {
        assertThat(DisplayText.wrap("abcdefg", 3)).containsExactly("abc", "def", "g");
        assertThat(DisplayText.wrapWords("one two three", 7)).containsExactly("one two", "three");
        assertThat(DisplayText.wrapWords("abcdefghij k", 4)).containsExactly("abcd", "efgh", "ij k");
    }
}
