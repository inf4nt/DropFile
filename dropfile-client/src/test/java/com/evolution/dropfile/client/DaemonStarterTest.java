package com.evolution.dropfile.client;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DaemonStarterTest {

    @TempDir
    Path home;

    @Test
    void saysWhichFileIsMissing() {
        assertThatThrownBy(() -> new DaemonStarter(home, false).start())
                .isInstanceOf(FileNotFoundException.class)
                .hasMessage("Daemon start failed. Executable file not found: " + home.resolve("bin").resolve("dropfd"));
        assertThatThrownBy(() -> new DaemonStarter(home, true).start())
                .isInstanceOf(FileNotFoundException.class)
                .hasMessageEndingWith("dropfd.cmd");
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void startsTheLauncherSoThatAClosedTerminalDoesNotStopIt() throws IOException, InterruptedException {
        Path bin = Files.createDirectory(home.resolve("bin"));
        Path script = Files.writeString(bin.resolve("dropfd"), "#!/bin/sh\nkill -HUP $$\nexit 7\n");
        Files.setPosixFilePermissions(script, PosixFilePermissions.fromString("rwx------"));

        assertThat(new DaemonStarter(home, false).start().waitFor()).isEqualTo(7);
    }
}
