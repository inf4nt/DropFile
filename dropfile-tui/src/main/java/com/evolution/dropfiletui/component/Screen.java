package com.evolution.dropfiletui.component;

import dev.tamboui.toolkit.element.Element;

import java.time.Instant;
import java.util.List;

public interface Screen {

    String title();

    /**
     * The picture of this moment, built for every frame.
     *
     * @param active false while a dialog lies above: then no element may be focusable or have a key handler
     */
    Element element(boolean active);

    /** Id of the element that has the keyboard when the screen opens. */
    String focus();

    /** What can be done here, in the order of the hints. */
    List<Action> actions();

    /** The line above the hints. */
    default String status() {
        return "";
    }

    /** True for dialogs. */
    default boolean overlay() {
        return false;
    }

    default void opened() {
    }

    /** Only the top screen gets it. */
    default void tick(Instant now) {
    }

    default void closed() {
    }
}
