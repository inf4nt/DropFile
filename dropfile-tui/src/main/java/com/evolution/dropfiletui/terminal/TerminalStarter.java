package com.evolution.dropfiletui.terminal;

import dev.tamboui.backend.jline3.JLineBackendProvider;
import dev.tamboui.backend.panama.PanamaBackendProvider;
import dev.tamboui.terminal.Backend;
import dev.tamboui.terminal.BackendFactory;
import dev.tamboui.terminal.BackendProvider;
import dev.tamboui.toolkit.app.ToolkitRunner;
import dev.tamboui.tui.TuiConfig;
import dev.tamboui.tui.bindings.Actions;
import dev.tamboui.tui.bindings.BindingSets;
import dev.tamboui.tui.bindings.Bindings;
import dev.tamboui.tui.error.RenderErrorHandler;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/** Opens the terminal with the first backend that works. */
@Component
public class TerminalStarter {

    private final List<BackendProvider> providers;

    @Autowired
    public TerminalStarter() {
        this(List.of(new PanamaBackendProvider(), new JLineBackendProvider()));
    }

    TerminalStarter(List<BackendProvider> providers) {
        this.providers = providers;
    }

    /**
     * Tries the providers in their order. If tamboui.backend or TAMBOUI_BACKEND is set, it takes
     * BackendFactory.create() of TamboUI instead, which reads both.
     */
    public ToolkitRunner start(RenderErrorHandler errorHandler) throws Exception {
        if (isChosen(System.getProperty("tamboui.backend")) || isChosen(System.getenv("TAMBOUI_BACKEND"))) {
            return open(BackendFactory.create(), errorHandler);
        }
        List<String> reasons = new ArrayList<>();
        for (BackendProvider provider : providers) {
            try {
                return open(provider.create(), errorHandler);
            } catch (Exception | LinkageError e) {
                reasons.add(provider.name() + ": " + e.getMessage());
            }
        }
        throw new IllegalStateException("No terminal backend works here. " + String.join("; ", reasons));
    }

    private boolean isChosen(String value) {
        return value != null && !value.isBlank();
    }

    private ToolkitRunner open(Backend backend, RenderErrorHandler errorHandler) throws Exception {
        // without the quit keys (q, Ctrl+C) and the debug overlay (Ctrl+Shift+F12) of TamboUI
        Bindings bindings = BindingSets.defaults().toBuilder()
                .unbind(Actions.QUIT)
                .unbind(Actions.TOGGLE_DEBUG_OVERLAY)
                .build();
        return ToolkitRunner.create(TuiConfig.builder()
                .backend(backend)
                .noTick()
                .bracketedPaste(true)
                .bindings(bindings)
                .errorHandler(errorHandler)
                .build());
    }
}
