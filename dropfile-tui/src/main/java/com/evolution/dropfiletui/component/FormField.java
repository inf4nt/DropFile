package com.evolution.dropfiletui.component;

import dev.tamboui.widgets.input.TextInputState;

import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

/** One field of a form. It holds its value, so a section reads it after the submit. */
public abstract sealed class FormField {

    private final String label;

    private BooleanSupplier visible = () -> true;

    private FormField(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    /** A field that is not visible is not drawn, gets no focus and is not checked. */
    public FormField visibleWhen(BooleanSupplier condition) {
        this.visible = condition;
        return this;
    }

    boolean visible() {
        return visible.getAsBoolean();
    }

    /** The problem of the value, or null. */
    String problem() {
        return null;
    }

    public static final class Text extends FormField {

        private final TextInputState state = new TextInputState();

        private final boolean masked;

        private Function<String, String> check = value -> null;

        public Text(String label, String value, boolean masked) {
            super(label);
            this.masked = masked;
            state.setText(value);
            state.moveCursorToEnd();
        }

        /** @param check gives the problem of a value, or null */
        public Text checkedBy(Function<String, String> check) {
            this.check = check;
            return this;
        }

        /** Exactly what was typed; a paste loses its line breaks and other control characters. */
        public String value() {
            PastedText.clean(state);
            return state.text();
        }

        TextInputState state() {
            return state;
        }

        boolean masked() {
            return masked;
        }

        @Override
        String problem() {
            return check.apply(value());
        }
    }

    public static final class Check extends FormField {

        private boolean value;

        public Check(String label, boolean value) {
            super(label);
            this.value = value;
        }

        public boolean value() {
            return value;
        }

        void change() {
            value = !value;
        }
    }

    public static final class Choice extends FormField {

        private final List<String> options;

        private int index;

        public Choice(String label, List<String> options) {
            this(label, options, 0);
        }

        public Choice(String label, List<String> options, int start) {
            super(label);
            this.options = List.copyOf(options);
            this.index = start;
        }

        public int index() {
            return index;
        }

        String option() {
            return options.get(index);
        }

        void change(int step) {
            index = Math.floorMod(index + step, options.size());
        }
    }
}
