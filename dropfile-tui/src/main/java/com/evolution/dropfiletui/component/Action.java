package com.evolution.dropfiletui.component;

/**
 * Something that can be done on a screen.
 *
 * @param run null for a hint: the focused element uses the key itself
 */
public record Action(Shortcut shortcut, String name, boolean enabled, Runnable run) {

    public static Action hint(Shortcut shortcut, String name) {
        return new Action(shortcut, name, true, null);
    }
}
