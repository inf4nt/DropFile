package com.evolution.dropfiletui.app;

import com.evolution.dropfiletui.component.Action;
import com.evolution.dropfiletui.component.Screen;
import com.evolution.dropfiletui.component.Shortcut;
import dev.tamboui.toolkit.Toolkit;
import dev.tamboui.toolkit.element.Element;
import dev.tamboui.tui.event.KeyCode;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TuiApplicationTest {

    private static class Sample implements Screen {

        private int ticks;

        private int runs;

        private boolean broken;

        private boolean neverDrawn;

        @Override
        public String title() {
            return "sample";
        }

        @Override
        public Element element(boolean active) {
            if (broken || neverDrawn) {
                throw new IllegalStateException("cannot draw");
            }
            return Toolkit.text("content");
        }

        @Override
        public String focus() {
            return "none";
        }

        @Override
        public List<Action> actions() {
            return List.of(
                    new Action(Shortcut.NEW, "new thing", true, () -> runs++),
                    new Action(Shortcut.REMOVE, "remove", false, () -> runs++),
                    new Action(Shortcut.NONE, "throw", true, () -> {
                        throw new IllegalStateException("boom \u001B[31m");
                    }),
                    new Action(Shortcut.NONE, "break", true, () -> broken = true));
        }

        @Override
        public void tick(Instant now) {
            ticks++;
        }
    }

    private final Sample sample = new Sample();

    private TestUi start(int width, int height) {
        return new TestUi(width, height, ui -> sample);
    }

    @Test
    void frameShowsTitleContentAndHints() {
        try (TestUi ui = start(40, 12)) {
            assertThat(ui.screen()).contains("dropft: sample", "content", "^N new thing", "Esc quit  ^G actions");
        }
    }

    @Test
    void tooSmallWindowOnlyQuits() {
        try (TestUi ui = start(39, 12)) {
            assertThat(ui.screen()).contains("Need 40x12, now 39x12");
            ui.ctrl('n');
            assertThat(sample.runs).isZero();
            ui.ctrl('q');
            assertThat(ui.quit()).isTrue();
        }
    }

    @Test
    void escapeOnTheFirstScreenQuits() {
        try (TestUi ui = start(80, 24)) {
            ui.key(KeyCode.ESCAPE);
            assertThat(ui.quit()).isTrue();
        }
    }

    @Test
    void disabledActionOnlySaysSo() {
        try (TestUi ui = start(80, 24)) {
            ui.ctrl('d');
            assertThat(sample.runs).isZero();
            assertThat(ui.screen()).contains("Not available now: remove");
        }
    }

    @Test
    void listOfActionsRunsAnAction() {
        try (TestUi ui = start(40, 12)) {
            ui.ctrl('g');
            assertThat(ui.screen()).contains("Actions: sample", "Ctrl+N     new thing");
            ui.key(KeyCode.ENTER);
            assertThat(sample.runs).isEqualTo(1);
            assertThat(ui.screen()).doesNotContain("Actions:");
        }
    }

    @Test
    void exceptionOpensTheInternalErrorAndTheNextKeyWorks() {
        try (TestUi ui = start(80, 24)) {
            ui.key(KeyCode.ENTER);
            ui.key(KeyCode.DOWN);
            ui.key(KeyCode.DOWN);
            ui.key(KeyCode.ENTER);
            assertThat(ui.screen()).contains("Internal error", "boom �[31m").doesNotContain("\u001B");
            ui.key(KeyCode.ESCAPE);
            ui.ctrl('n');
            assertThat(sample.runs).isEqualTo(1);
            assertThat(ui.ended()).isFalse();
        }
    }

    @Test
    void screenThatCanNeverBeDrawnEndsTheProgram() {
        try (TestUi ui = start(80, 24)) {
            sample.neverDrawn = true;
            ui.draw();
            ui.draw();
            assertThat(ui.ended()).isTrue();
            assertThat(ui.application.failure()).hasValueSatisfying(
                    failure -> assertThat(failure).hasMessage("cannot draw"));
        }
    }

    @Test
    void ticksStopAfterTwentyMinutesWithoutInput() {
        try (TestUi ui = start(80, 24)) {
            ui.tick();
            assertThat(sample.ticks).isEqualTo(1);
            ui.clock.forward(Duration.ofMinutes(20));
            ui.tick();
            assertThat(sample.ticks).isEqualTo(1);
            assertThat(ui.screen()).contains("paused, press a key");
            ui.ctrl('n');
            ui.tick();
            assertThat(sample.ticks).isEqualTo(2);
            assertThat(ui.screen()).doesNotContain("paused");
        }
    }
}
