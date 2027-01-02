package com.evolution.dropfiletui.component;

import java.util.Comparator;
import java.util.function.Function;

/**
 * One column of a table.
 *
 * @param priority 0 is always shown; of the others the largest number is hidden first
 */
public record Column<T>(String title, int priority, int minWidth, int maxWidth, Fit fit,
                        Function<T, String> text, Comparator<T> order) {

    public enum Fit {
        END, MIDDLE
    }
}
