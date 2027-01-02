package com.evolution.dropfiletui.file;

import com.evolution.dropfiletui.app.TestUi;
import dev.tamboui.tui.event.KeyCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class FilePickerTest {

    @TempDir
    Path folder;

    private final List<Path> chosen = new ArrayList<>();

    private LocalFiles files;

    private TestUi start(FilePicker.Mode mode) throws IOException {
        Files.createDirectory(folder.resolve("photos"));
        Files.writeString(folder.resolve("photos").resolve("cat.jpg"), "cat");
        Files.writeString(folder.resolve("report.pdf"), "report");
        Files.writeString(folder.resolve(".secret"), "hidden");
        files = new LocalFiles(folder, false);
        TestUi ui = new TestUi(40, 12, context -> new FilePicker("add: choose", mode, files, context, chosen::add));
        ui.awaitText("report.pdf");
        return ui;
    }

    @Test
    void showsFoldersFirstAndHidesHiddenFiles() throws IOException {
        try (TestUi ui = start(FilePicker.Mode.FILE)) {
            String screen = ui.screen();
            assertThat(screen).contains("photos/", "report.pdf").doesNotContain(".secret", " of ");
            assertThat(screen.indexOf("photos/")).isLessThan(screen.indexOf("report.pdf"));
            ui.ctrl('u');
            assertThat(ui.screen()).contains(".secret");
        }
    }

    @Test
    void opensAFolderAndGoesUpToTheSameRow() throws IOException {
        try (TestUi ui = start(FilePicker.Mode.FILE)) {
            ui.key(KeyCode.ENTER);
            ui.awaitText("cat.jpg");
            ui.key(KeyCode.BACKSPACE);
            ui.awaitText("report.pdf");
            ui.key(KeyCode.ENTER);
            ui.awaitText("cat.jpg");
        }
    }

    @Test
    void aFolderIsChosenWithSpaceOnlyWhereFoldersAreAllowed() throws IOException {
        try (TestUi ui = start(FilePicker.Mode.FILE)) {
            ui.key(' ');
            assertThat(ui.screen()).contains("Only a file can be chosen here");
            assertThat(chosen).isEmpty();
        }
        Files.delete(folder.resolve("photos").resolve("cat.jpg"));
        Files.delete(folder.resolve("photos"));
        Files.delete(folder.resolve("report.pdf"));
        Files.delete(folder.resolve(".secret"));
        try (TestUi ui = start(FilePicker.Mode.FILE_OR_DIRECTORY)) {
            assertThat(ui.screen()).contains("Space choose");
            ui.key(' ');
            assertThat(chosen).containsExactly(folder.resolve("photos"));
        }
    }

    @Test
    void enterOnAFileChoosesItAndTheFolderIsRemembered() throws IOException {
        try (TestUi ui = start(FilePicker.Mode.FILE)) {
            ui.key(KeyCode.DOWN);
            ui.key(KeyCode.ENTER);
            assertThat(chosen).containsExactly(folder.resolve("report.pdf"));
            assertThat(files.start()).isEqualTo(folder);
        }
    }

    @Test
    void completesATypedPathAndGoesThere() throws IOException {
        try (TestUi ui = start(FilePicker.Mode.FILE)) {
            ui.key(KeyCode.TAB);
            assertThat(ui.focused()).isEqualTo("path");
            ui.type("PHO");
            ui.key(KeyCode.TAB);
            ui.awaitText("/photos/");
            ui.key(KeyCode.ENTER);
            ui.awaitText("cat.jpg");
            assertThat(chosen).isEmpty();
        }
    }

    @Test
    void aTypedFileIsShownNotChosen() throws IOException {
        try (TestUi ui = start(FilePicker.Mode.FILE)) {
            ui.key(KeyCode.TAB);
            ui.paste("photos/cat.jpg\n");
            ui.key(KeyCode.ENTER);
            ui.awaitText("cat.jpg ");
            assertThat(chosen).isEmpty();
        }
    }

    @Test
    void aFolderThatCannotBeOpenedLeavesTheOneShown() throws IOException {
        try (TestUi ui = start(FilePicker.Mode.FILE)) {
            ui.key(KeyCode.TAB);
            ui.type("nowhere");
            ui.key(KeyCode.ENTER);
            ui.awaitText("Does not exist");
            assertThat(ui.screen()).contains("report.pdf");
        }
    }
}
