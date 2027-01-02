package com.evolution.dropfiletui.text;

import dev.tamboui.text.CharWidth;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;

/**
 * Text that is drawn: cleaned of everything that could reach the terminal as a command, and cut or wrapped
 * by terminal columns.
 */
public class DisplayText {

    private static final String ELLIPSIS = "…";

    private static final int MAX_EXTENSION = 10;

    public static String clean(String value) {
        if (value == null) {
            return "";
        }
        StringBuilder result = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); ) {
            int codePoint = value.codePointAt(i);
            i += Character.charCount(codePoint);
            if (codePoint == 0x200C || codePoint == 0x200D || (codePoint >= 0xFE00 && codePoint <= 0xFE0F)) {
                continue;
            }
            switch (Character.getType(codePoint)) {
                case Character.CONTROL, Character.FORMAT, Character.SURROGATE, Character.PRIVATE_USE,
                     Character.UNASSIGNED, Character.LINE_SEPARATOR, Character.PARAGRAPH_SEPARATOR ->
                        result.append('�');
                default -> result.appendCodePoint(codePoint);
            }
        }
        return Normalizer.normalize(result, Normalizer.Form.NFC);
    }

    public static int width(String value) {
        int width = 0;
        for (int i = 0; i < value.length(); ) {
            int codePoint = value.codePointAt(i);
            i += Character.charCount(codePoint);
            width += CharWidth.of(codePoint);
        }
        return width;
    }

    /** "long na…" */
    public static String fitEnd(String value, int width) {
        if (width(value) <= width) {
            return value;
        }
        if (width <= 0) {
            return "";
        }
        return head(value, width - 1) + ELLIPSIS;
    }

    /** "…/docs/2026" */
    public static String fitStart(String value, int width) {
        if (width(value) <= width) {
            return value;
        }
        if (width <= 0) {
            return "";
        }
        return ELLIPSIS + tail(value, width - 1);
    }

    /** "Annual rep…igned).pdf" */
    public static String fitMiddle(String value, int width) {
        if (width(value) <= width) {
            return value;
        }
        int dot = value.lastIndexOf('.');
        String extension = "";
        if (dot > 0 && value.length() - dot <= MAX_EXTENSION) {
            extension = value.substring(dot);
        }
        String name = value.substring(0, value.length() - extension.length());
        int room = width - width(extension) - 1;
        if (room < 2) {
            return fitEnd(value, width);
        }
        int end = room / 3;
        return head(name, room - end) + ELLIPSIS + tail(name, end) + extension;
    }

    private static String head(String value, int width) {
        int used = 0;
        int i = 0;
        while (i < value.length()) {
            int codePoint = value.codePointAt(i);
            int next = used + CharWidth.of(codePoint);
            if (next > width) {
                break;
            }
            used = next;
            i += Character.charCount(codePoint);
        }
        return value.substring(0, i);
    }

    private static String tail(String value, int width) {
        int used = 0;
        int i = value.length();
        while (i > 0) {
            int codePoint = value.codePointBefore(i);
            int next = used + CharWidth.of(codePoint);
            if (next > width) {
                break;
            }
            used = next;
            i -= Character.charCount(codePoint);
        }
        // a combining mark must not start the tail without its base
        while (i < value.length() && CharWidth.of(value.codePointAt(i)) == 0) {
            i += Character.charCount(value.codePointAt(i));
        }
        return value.substring(i);
    }

    /** Cuts anywhere: for values that are to be copied. */
    public static List<String> wrap(String value, int width) {
        List<String> lines = new ArrayList<>();
        int max = Math.max(2, width);
        String rest = value;
        while (width(rest) > max) {
            String line = head(rest, max);
            lines.add(line);
            rest = rest.substring(line.length());
        }
        lines.add(rest);
        return lines;
    }

    /** Wraps at spaces: for sentences. A word that does not fit a line is cut. */
    public static List<String> wrapWords(String value, int width) {
        List<String> lines = new ArrayList<>();
        int max = Math.max(2, width);
        StringBuilder line = new StringBuilder();
        for (String word : value.split(" ", -1)) {
            if (!line.isEmpty()) {
                if (width(line.toString()) + 1 + width(word) <= max) {
                    line.append(' ').append(word);
                    continue;
                }
                lines.add(line.toString());
                line.setLength(0);
            }
            List<String> parts = wrap(word, max);
            lines.addAll(parts.subList(0, parts.size() - 1));
            line.append(parts.getLast());
        }
        lines.add(line.toString());
        return lines;
    }
}
