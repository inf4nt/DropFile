package com.evolution.dropfiletui.app;

import dev.tamboui.tui.event.Event;

/** An event that carries a result to the UI thread. */
public record UiTask(Runnable action) implements Event {
}
