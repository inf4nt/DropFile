package com.evolution.dropfiletui.component;

import com.evolution.dropfiletui.text.DisplayText;
import dev.tamboui.layout.Rect;
import dev.tamboui.layout.Size;
import dev.tamboui.style.Style;
import dev.tamboui.terminal.Frame;
import dev.tamboui.toolkit.Toolkit;
import dev.tamboui.toolkit.element.RenderContext;
import dev.tamboui.toolkit.element.StyledElement;
import dev.tamboui.toolkit.event.EventResult;
import dev.tamboui.tui.event.KeyCode;
import dev.tamboui.tui.event.KeyEvent;
import dev.tamboui.tui.event.PasteEvent;
import dev.tamboui.widgets.input.TextInputState;

import java.util.ArrayList;
import java.util.List;

/** The options of a command as fields, with a button that submits and one that cancels. */
public class FormDialog extends Dialog {

    private static final String SUBMIT = "form-submit";

    private static final String CANCEL = "form-cancel";

    private static final String FIELD = "form-field-";

    private final ScreenStack screens;

    private final List<String> notes;

    private final List<FormField> fields;

    private final int labelWidth;

    private final String submitLabel;

    private final FormField first;

    private final Runnable onSubmit;

    /** True after the first submit: from then on the problem line is kept up to date. */
    private boolean checked;

    private String busyText;

    private Runnable onCancel;

    /**
     * @param first    the field that has the focus when the form opens, or null for the submit button
     * @param onSubmit runs when all visible fields are fine; the form stays open
     */
    public FormDialog(ScreenStack screens, String title, List<String> notes, List<FormField> fields, int labelWidth,
                      String submitLabel, FormField first, Runnable onSubmit) {
        super(title);
        this.screens = screens;
        this.notes = notes;
        this.fields = fields;
        this.labelWidth = labelWidth;
        this.submitLabel = submitLabel;
        this.first = first;
        this.onSubmit = onSubmit;
    }

    public void close() {
        screens.close(this);
    }

    /** The text stands in place of the fields, and "Cancel" is the only button. */
    public void showBusy(String text, Runnable cancel) {
        busyText = text;
        onCancel = cancel;
        screens.focus().moveTo(CANCEL);
    }

    /** The fields are back with their values, after a failed piece of work. */
    public void showReady() {
        busyText = null;
        screens.focus().moveTo(SUBMIT);
    }

    @Override
    public String focus() {
        return first == null ? SUBMIT : FIELD + fields.indexOf(first);
    }

    @Override
    protected dev.tamboui.toolkit.elements.Column content(Size size) {
        dev.tamboui.toolkit.elements.Column column = Toolkit.column();
        if (busyText != null) {
            column.add(Toolkit.text(busyText).length(1));
            column.add(Toolkit.text("").length(1));
            column.add(Toolkit.row(new Button(CANCEL, "Cancel").length(10)).length(1));
            return column;
        }
        for (String note : notes) {
            column.add(Toolkit.text(DisplayText.fitMiddle(DisplayText.clean(note), size.width())).length(1));
        }
        for (int i = 0; i < fields.size(); i++) {
            FormField field = fields.get(i);
            if (field.visible()) {
                column.add(new FieldElement(field, FIELD + i).length(1));
            }
        }
        String problem = checked ? firstProblem() : null;
        Lines line = new Lines().addAll(problem == null ? List.of("") : DisplayText.wrapWords(problem, size.width()));
        column.add(line.length(line.count()));
        column.add(Toolkit.row(
                        new Button(SUBMIT, submitLabel).length(submitLabel.length() + 4),
                        new Button(CANCEL, "Cancel").length(10))
                .spacing(2)
                .length(1));
        return column;
    }

    private String firstProblem() {
        return fields.stream()
                .filter(FormField::visible)
                .map(FormField::problem)
                .filter(problem -> problem != null)
                .findFirst()
                .orElse(null);
    }

    @Override
    public List<Action> actions() {
        if (busyText != null) {
            return List.of(
                    new Action(Shortcut.OPEN, "cancel", true, this::cancelWork),
                    new Action(Shortcut.BACK, "cancel", true, this::cancelWork));
        }
        FormField focused = focusedField();
        List<Action> actions = new ArrayList<>();
        switch (focused) {
            case FormField.Check check -> {
                actions.add(new Action(Shortcut.OPEN, "change", true, check::change));
                actions.add(new Action(Shortcut.SELECT, "change", true, check::change));
            }
            case FormField.Choice choice -> {
                actions.add(Action.hint(Shortcut.ARROWS, "change"));
                actions.add(new Action(Shortcut.OPEN, submitLabel.toLowerCase(), true, this::submit));
            }
            case null -> {
                boolean cancel = screens.focus().isOn(CANCEL);
                actions.add(new Action(Shortcut.OPEN, (cancel ? "cancel" : submitLabel.toLowerCase()), true,
                        cancel ? this::close : this::submit));
            }
            case FormField.Text text -> actions.add(
                    new Action(Shortcut.OPEN, submitLabel.toLowerCase(), true, this::submit));
        }
        actions.add(Action.hint(Shortcut.NEXT, "next"));
        actions.add(new Action(Shortcut.BACK, "cancel", true, this::close));
        return actions;
    }

    private FormField focusedField() {
        for (int i = 0; i < fields.size(); i++) {
            if (screens.focus().isOn(FIELD + i)) {
                return fields.get(i);
            }
        }
        return null;
    }

    private void cancelWork() {
        close();
        onCancel.run();
    }

    private void submit() {
        checked = true;
        for (int i = 0; i < fields.size(); i++) {
            FormField field = fields.get(i);
            if (field.visible() && field.problem() != null) {
                screens.focus().moveTo(FIELD + i);
                return;
            }
        }
        onSubmit.run();
    }

    /** The label and, one space after the label width, the value. */
    private class FieldElement extends StyledElement<FieldElement> {

        private final FormField field;

        private FieldElement(FormField field, String id) {
            this.field = field;
            id(id);
            focusable();
        }

        @Override
        public dev.tamboui.toolkit.element.Size preferredSize(int availableWidth, int availableHeight,
                                                              RenderContext context) {
            return dev.tamboui.toolkit.element.Size.of(Math.max(0, availableWidth), 1);
        }

        @Override
        protected void renderContent(Frame frame, Rect area, RenderContext context) {
            boolean focused = context.isFocused(id());
            Style style = context.currentStyle();
            frame.buffer().setString(area.x(), area.y(), DisplayText.fitEnd(field.label(), labelWidth), style);
            int x = area.x() + labelWidth + 1;
            int width = area.width() - labelWidth - 1;
            if (width <= 0) {
                return;
            }
            switch (field) {
                case FormField.Check check -> frame.buffer().setString(x, area.y(), check.value() ? "[x]" : "[ ]",
                        focused ? style.reversed() : style);
                case FormField.Choice choice -> frame.buffer().setString(x, area.y(),
                        "< " + DisplayText.fitMiddle(choice.option(), Math.max(1, width - 4)) + " >",
                        focused ? style.reversed() : style);
                case FormField.Text text -> drawText(frame, x, area.y(), width, text, focused, style);
            }
        }

        private void drawText(Frame frame, int x, int y, int width, FormField.Text field, boolean focused,
                              Style style) {
            TextInputState state = field.state();
            PastedText.clean(state);
            String text = state.text();
            int cursor = Math.min(state.cursorPosition(), text.length());
            String before = shown(field, text.substring(0, cursor));
            String after = shown(field, text.substring(cursor));
            if (!focused) {
                frame.buffer().setString(x, y, DisplayText.fitEnd(before + after, width), style);
                return;
            }
            // the start goes out of sight until the cursor has a cell
            while (DisplayText.width(before) > width - 1) {
                before = before.substring(Character.charCount(before.codePointAt(0)));
            }
            int at = DisplayText.width(before);
            String under = after.isEmpty() ? " " : after.substring(0, Character.charCount(after.codePointAt(0)));
            String rest = after.isEmpty() ? "" : after.substring(under.length());
            frame.buffer().setString(x, y, before, style);
            frame.buffer().setString(x + at, y, under, style.reversed());
            int left = width - at - DisplayText.width(under);
            if (left > 0) {
                frame.buffer().setString(x + at + DisplayText.width(under), y, DisplayText.fitEnd(rest, left), style);
            }
        }

        private String shown(FormField.Text field, String part) {
            return field.masked() ? "*".repeat(part.codePointCount(0, part.length())) : DisplayText.clean(part);
        }

        @Override
        public EventResult handlePasteEvent(PasteEvent event) {
            if (field instanceof FormField.Text text) {
                text.state().insert(event.text());
                return EventResult.HANDLED;
            }
            return EventResult.UNHANDLED;
        }

        @Override
        public EventResult handleKeyEvent(KeyEvent event, boolean focused) {
            if (!focused || event.hasCtrl() || event.hasAlt()) {
                return EventResult.UNHANDLED;
            }
            if (field instanceof FormField.Choice choice) {
                if (event.code() == KeyCode.LEFT || event.code() == KeyCode.UP) {
                    choice.change(-1);
                    return EventResult.HANDLED;
                }
                if (event.code() == KeyCode.RIGHT || event.code() == KeyCode.DOWN) {
                    choice.change(1);
                    return EventResult.HANDLED;
                }
                return EventResult.UNHANDLED;
            }
            if (event.code() == KeyCode.UP) {
                return EventResult.FOCUS_PREVIOUS;
            }
            if (event.code() == KeyCode.DOWN) {
                return EventResult.FOCUS_NEXT;
            }
            if (field instanceof FormField.Text text && event.code() != KeyCode.TAB
                    && Toolkit.handleTextInputKey(text.state(), event)) {
                return EventResult.HANDLED;
            }
            return EventResult.UNHANDLED;
        }
    }
}
