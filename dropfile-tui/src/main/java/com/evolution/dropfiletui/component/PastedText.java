package com.evolution.dropfiletui.component;

import dev.tamboui.widgets.input.TextInputState;

/** A paste keeps its line breaks and control characters in the text field of the Toolkit. */
public class PastedText {

    public static void clean(TextInputState field) {
        String text = field.text();
        String cleaned = strip(text);
        if (cleaned.equals(text)) {
            return;
        }
        int cursor = strip(text.substring(0, Math.min(field.cursorPosition(), text.length()))).length();
        field.setText(cleaned);
        field.moveCursorToStart();
        while (field.cursorPosition() < cursor) {
            field.moveCursorRight();
        }
    }

    private static String strip(String value) {
        StringBuilder result = new StringBuilder(value.length());
        value.codePoints()
                .filter(codePoint -> {
                    int type = Character.getType(codePoint);
                    return type != Character.CONTROL && type != Character.LINE_SEPARATOR
                            && type != Character.PARAGRAPH_SEPARATOR;
                })
                .forEach(result::appendCodePoint);
        return result.toString();
    }
}
