package com.evolution.dropfile.client;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Starts the daemon of an installation. */
public class DaemonStarter {

    private final Path applicationHome;

    private final boolean windows;

    public DaemonStarter(Path applicationHome, boolean windows) {
        this.applicationHome = applicationHome;
        this.windows = windows;
    }

    /** @throws FileNotFoundException if bin/dropfd (bin\dropfd.cmd) does not exist */
    public Process start() throws IOException {
        Path executable = applicationHome.resolve("bin").resolve(windows ? "dropfd.cmd" : "dropfd")
                .toAbsolutePath()
                .normalize();
        if (Files.notExists(executable)) {
            throw new FileNotFoundException("Daemon start failed. Executable file not found: " + executable);
        }
        return new ProcessBuilder(command(executable.toString()))
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start();
    }

    /**
     * Elsewhere than on Windows a child of this program gets the hang-up signal when the terminal closes,
     * so it is started with that signal ignored.
     */
    private List<String> command(String executable) {
        return windows
                ? List.of(executable)
                : List.of("sh", "-c", "trap '' HUP; exec \"$0\"", executable);
    }
}
