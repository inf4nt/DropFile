package com.evolution.dropfiletui.component;

import com.evolution.dropfiletui.text.DisplayText;
import dev.tamboui.layout.Size;
import dev.tamboui.text.Line;
import dev.tamboui.text.Text;
import dev.tamboui.toolkit.Toolkit;
import dev.tamboui.toolkit.elements.RichTextAreaElement;
import dev.tamboui.toolkit.event.EventResult;
import dev.tamboui.tui.event.KeyEvent;
import dev.tamboui.widgets.common.ScrollBarPolicy;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.List;

/** What failed and why, with the stack trace behind "Details". */
public class ErrorDialog extends Dialog {

    private static final String CLOSE = "error-close";

    private static final String DETAILS = "error-details";

    private final ScreenStack screens;

    private final String what;

    private final String message;

    private final Throwable failure;

    private final RichTextAreaElement area = Toolkit.richTextArea();

    private boolean details;

    public ErrorDialog(ScreenStack screens, String what, String message, Throwable failure) {
        super("Error");
        this.screens = screens;
        this.what = what;
        this.message = message;
        this.failure = failure;
    }

    @Override
    protected dev.tamboui.toolkit.elements.Column content(Size size) {
        int height = Math.max(1, size.height() - 1);
        // the scroll bar takes a column of its own
        int width = Math.max(1, size.width() - 1);
        List<String> lines = new ArrayList<>();
        if (details) {
            for (String line : stackTrace().split("\n")) {
                lines.addAll(DisplayText.wrap(DisplayText.clean(line.replace("\t", "    ").replace("\r", "")), width));
            }
        } else {
            lines.addAll(DisplayText.wrapWords(DisplayText.clean(what), width));
            for (String part : String.valueOf(message).split("\n")) {
                lines.addAll(DisplayText.wrapWords(DisplayText.clean(part), width));
            }
        }
        boolean blank = lines.size() < height;
        area.text(Text.from(lines.stream().map(Line::from).toList()));
        area.scrollbar(ScrollBarPolicy.AS_NEEDED);
        int shown = Math.min(lines.size(), height);
        Button close = new Button(CLOSE, "Close").onKeyEvent(this::scroll);
        dev.tamboui.toolkit.elements.Row buttons = Toolkit.row(close.length(9)).spacing(2);
        if (!details && failure != null) {
            buttons.add(new Button(DETAILS, "Details").onKeyEvent(this::scroll).length(11));
        }
        dev.tamboui.toolkit.elements.Column column = Toolkit.column(area.length(shown));
        if (blank) {
            column.add(Toolkit.text("").length(1));
        }
        column.add(buttons.length(1));
        return column;
    }

    private EventResult scroll(KeyEvent key) {
        if (key.hasCtrl() || key.hasAlt()) {
            return EventResult.UNHANDLED;
        }
        switch (key.code()) {
            case UP -> area.state().scrollUp();
            case DOWN -> area.state().scrollDown();
            case PAGE_UP -> area.state().pageUp();
            case PAGE_DOWN -> area.state().pageDown();
            case HOME -> area.state().scrollToTop();
            case END -> area.state().scrollToBottom();
            default -> {
                return EventResult.UNHANDLED;
            }
        }
        return EventResult.HANDLED;
    }

    private String stackTrace() {
        StringWriter writer = new StringWriter();
        failure.printStackTrace(new PrintWriter(writer));
        return writer.toString();
    }

    @Override
    public String focus() {
        return CLOSE;
    }

    @Override
    public List<Action> actions() {
        boolean onDetails = screens.focus().isOn(DETAILS);
        return List.of(
                new Action(Shortcut.OPEN, onDetails ? "details" : "close", true, this::press),
                new Action(Shortcut.BACK, "close", true, () -> screens.close(this)));
    }

    private void press() {
        if (screens.focus().isOn(DETAILS)) {
            details = true;
            area.state().scrollToTop();
            screens.focus().moveTo(CLOSE);
        } else {
            screens.close(this);
        }
    }
}
