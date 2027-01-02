package com.evolution.dropfiletui.terminal;

import com.evolution.dropfiletui.app.TuiApplication;
import dev.tamboui.toolkit.app.ToolkitRunner;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.io.Console;

/** Runs the UI on the terminal and reports the error that ended it. */
@Component
@RequiredArgsConstructor
public class TerminalUi {

    private final TerminalStarter starter;

    private final TuiApplication application;

    /** Blocks until the user quits. @return the exit code */
    public int run() throws Exception {
        Console console = System.console();
        if (console == null || !console.isTerminal()) {
            System.err.println("dropft needs a terminal. Its input and output cannot be redirected");
            return 1;
        }
        try (ToolkitRunner runner = starter.start(application)) {
            application.run(runner);
        }
        return application.failure()
                .map(failure -> {
                    failure.printStackTrace();
                    return 1;
                })
                .orElse(0);
    }
}
