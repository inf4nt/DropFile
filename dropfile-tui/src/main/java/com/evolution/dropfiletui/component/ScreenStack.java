package com.evolution.dropfiletui.component;

import java.util.ArrayList;
import java.util.List;

/** The open screens, and the focus that each of them had. */
public class ScreenStack {

    private final List<Entry> entries = new ArrayList<>();

    private final Focus focus;

    public ScreenStack(Focus focus) {
        this.focus = focus;
    }

    public Focus focus() {
        return focus;
    }

    public void push(Screen screen) {
        if (!entries.isEmpty()) {
            entries.getLast().focus = focus.id();
        }
        entries.add(new Entry(screen));
        focus.moveTo(screen.focus());
        screen.opened();
    }

    /** Also closes everything above it. Does nothing if the screen is not open. */
    public void close(Screen screen) {
        for (int i = entries.size() - 1; i >= 0; i--) {
            if (entries.get(i).screen == screen) {
                closeFrom(i);
                return;
            }
        }
    }

    public void closeToFirst() {
        closeFrom(1);
    }

    private void closeFrom(int index) {
        if (index >= entries.size()) {
            return;
        }
        while (entries.size() > index) {
            entries.removeLast().screen.closed();
        }
        if (!entries.isEmpty()) {
            focus.moveTo(entries.getLast().focus);
        }
    }

    public Screen top() {
        return entries.getLast().screen;
    }

    /** The topmost screen that is not a dialog. */
    public Screen base() {
        for (int i = entries.size() - 1; i >= 0; i--) {
            if (!entries.get(i).screen.overlay()) {
                return entries.get(i).screen;
            }
        }
        return top();
    }

    public int size() {
        return entries.size();
    }

    private static class Entry {

        private final Screen screen;

        private String focus;

        private Entry(Screen screen) {
            this.screen = screen;
            this.focus = screen.focus();
        }
    }
}
