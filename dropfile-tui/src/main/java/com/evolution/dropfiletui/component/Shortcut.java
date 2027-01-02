package com.evolution.dropfiletui.component;

import dev.tamboui.tui.event.KeyCode;
import dev.tamboui.tui.event.KeyEvent;

/**
 * The map of the keys, and the only place that compares them. The movement keys are not in it: the element
 * that has the focus uses them.
 */
public enum Shortcut {

    OPEN("Enter", null),
    BACK("Esc", null),
    PARENT("Backspace", null),
    SELECT("Space", null),
    NEXT("Tab", null),
    PREVIOUS("Shift+Tab", null),
    ARROWS("Arrows", null),
    NEW('n'),
    REMOVE('d'),
    REMOVE_ALL('x'),
    RECONNECT('e'),
    PING('y'),
    SELECT_VISIBLE('t'),
    FILTER('f'),
    SORT('o'),
    STATUS('l'),
    HIDDEN_FILES('u'),
    REFRESH('r'),
    HELP('g'),
    QUIT('q'),
    NONE("", null);

    private final String label;

    private final Character letter;

    Shortcut(String label, Character letter) {
        this.label = label;
        this.letter = letter;
    }

    Shortcut(char letter) {
        this("Ctrl+" + Character.toUpperCase(letter), letter);
    }

    /** "Ctrl+N" */
    public String label() {
        return label;
    }

    /** "^N" */
    public String hint() {
        return letter == null ? label : "^" + Character.toUpperCase(letter);
    }

    /** Combinations with Ctrl also work in a text field. */
    public boolean whileTyping() {
        return letter != null;
    }

    public boolean matches(KeyEvent key) {
        if (key.isRelease()) {
            return false;
        }
        if (letter != null) {
            if (this == REMOVE && plain(key, KeyCode.DELETE)) {
                return true;
            }
            if (key.code() != KeyCode.CHAR || !key.hasCtrl() || key.hasAlt()) {
                return false;
            }
            return key.isCharIgnoreCase(letter) || (this == QUIT && key.isCharIgnoreCase('c'));
        }
        return switch (this) {
            case OPEN -> plain(key, KeyCode.ENTER) || plain(key, KeyCode.KP_ENTER);
            case BACK -> plain(key, KeyCode.ESCAPE);
            case PARENT -> plain(key, KeyCode.BACKSPACE);
            case SELECT -> key.code() == KeyCode.CHAR && key.codePoint() == ' ' && !key.hasCtrl() && !key.hasAlt();
            case NEXT -> plain(key, KeyCode.TAB) && !key.hasShift();
            case PREVIOUS -> plain(key, KeyCode.TAB) && key.hasShift();
            case ARROWS -> plain(key, KeyCode.UP) || plain(key, KeyCode.DOWN)
                    || plain(key, KeyCode.LEFT) || plain(key, KeyCode.RIGHT);
            default -> false;
        };
    }

    private boolean plain(KeyEvent key, KeyCode code) {
        return key.code() == code && !key.hasCtrl() && !key.hasAlt();
    }
}
