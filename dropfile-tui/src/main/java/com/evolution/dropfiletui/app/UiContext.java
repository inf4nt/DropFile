package com.evolution.dropfiletui.app;

import com.evolution.dropfiletui.component.ScreenStack;

/** What every screen needs. */
public record UiContext(ScreenStack screens, BackgroundTasks tasks, MessageLine messages) {
}
