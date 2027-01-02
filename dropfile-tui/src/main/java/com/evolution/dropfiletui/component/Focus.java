package com.evolution.dropfiletui.component;

import dev.tamboui.toolkit.focus.FocusManager;

/** The focus of the Toolkit. Its manager exists only while the terminal is open, so it is connected later. */
public class Focus {

    private FocusManager manager;

    public void use(FocusManager manager) {
        this.manager = manager;
    }

    public boolean isOn(String id) {
        return id != null && id.equals(id());
    }

    public String id() {
        return manager == null ? null : manager.focusedId();
    }

    public void moveTo(String id) {
        if (manager != null && id != null) {
            manager.setFocus(id);
        }
    }
}
