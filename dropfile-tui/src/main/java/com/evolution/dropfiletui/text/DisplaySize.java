package com.evolution.dropfiletui.text;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The sizes that the daemon sends are text; tables sort them by their value. */
public class DisplaySize {

    private static final Pattern SIZE = Pattern.compile("([0-9]+(?:\\.[0-9]+)?)(B|KB|MB|GB)");

    /** -1 for a text that is not a size. */
    public static long bytes(String text) {
        Matcher matcher = SIZE.matcher(text == null ? "" : text);
        if (!matcher.matches()) {
            return -1;
        }
        long unit = switch (matcher.group(2)) {
            case "KB" -> 1024L;
            case "MB" -> 1024L * 1024;
            case "GB" -> 1024L * 1024 * 1024;
            default -> 1L;
        };
        return Math.round(Double.parseDouble(matcher.group(1)) * unit);
    }
}
