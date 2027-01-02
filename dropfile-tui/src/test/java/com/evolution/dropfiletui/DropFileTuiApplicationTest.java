package com.evolution.dropfiletui;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import static org.assertj.core.api.Assertions.assertThat;

@ExtendWith(OutputCaptureExtension.class)
class DropFileTuiApplicationTest {

    @Test
    void helpAndVersionNeedNoTerminal(CapturedOutput output) {
        assertThat(DropFileTuiApplication.start(new String[]{"--help"})).isZero();
        assertThat(DropFileTuiApplication.start(new String[]{"--version"})).isZero();
        assertThat(output.getOut()).contains("Usage: dropft [--help | --version]");
        assertThat(output.getErr()).isEmpty();
    }

    @Test
    void wrongArgumentsPrintTheUsageAsAnError(CapturedOutput output) {
        assertThat(DropFileTuiApplication.start(new String[]{"x"})).isEqualTo(2);
        assertThat(DropFileTuiApplication.start(new String[]{"--help", "x"})).isEqualTo(2);
        assertThat(output.getOut()).isEmpty();
        assertThat(output.getErr()).contains("Usage: dropft");
    }

    @Test
    void withoutATerminalNothingButTheReasonIsPrinted(CapturedOutput output) {
        assertThat(DropFileTuiApplication.start(new String[0])).isEqualTo(1);
        assertThat(output.getOut()).isEmpty();
        assertThat(output.getErr().strip())
                .isEqualTo("dropft needs a terminal. Its input and output cannot be redirected");
    }
}
