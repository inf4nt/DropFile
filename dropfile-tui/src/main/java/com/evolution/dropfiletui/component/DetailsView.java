package com.evolution.dropfiletui.component;

import com.evolution.dropfiletui.text.DisplayText;
import dev.tamboui.layout.Rect;
import dev.tamboui.style.Color;
import dev.tamboui.style.Style;
import dev.tamboui.terminal.Frame;
import dev.tamboui.toolkit.element.Element;
import dev.tamboui.toolkit.element.RenderContext;
import dev.tamboui.toolkit.element.Size;
import dev.tamboui.toolkit.element.StyledElement;
import dev.tamboui.toolkit.event.EventResult;
import dev.tamboui.tui.event.KeyEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** The full values of one object, to read and to copy. */
public class DetailsView {

    /** Id of the element with the text. */
    public static final String TEXT = "details";

    public sealed interface Part permits Value, Note, Picture {
    }

    /** Drawn black on white, or not at all if the area is too small for it. */
    public record Picture(QrCode code) implements Part {
    }

    private record Line(String text, boolean picture) {
    }

    /** Cut exactly where the line ends, to be copied. */
    public record Value(String label, String text) implements Part {
    }

    /** A sentence, wrapped at words. */
    public record Note(String text) implements Part {
    }

    private static final Style PICTURE = Style.EMPTY.fg(Color.BLACK).bg(Color.BRIGHT_WHITE);

    private final Supplier<List<Action>> actions;

    private List<Part> parts = List.of();

    private int top;

    private int page = 1;

    private int last;

    /** @param actions the actions of the screen that use Tab and Shift+Tab: otherwise the Toolkit moves the focus with them */
    public DetailsView(Supplier<List<Action>> actions) {
        this.actions = actions;
    }

    public void show(List<Part> parts) {
        this.parts = List.copyOf(parts);
    }

    public Element element(boolean active) {
        TextElement text = new TextElement();
        if (active) {
            text.id(TEXT).focusable().onKeyEvent(this::handleKey);
        }
        return text;
    }

    private EventResult handleKey(KeyEvent key) {
        for (Action action : actions.get()) {
            if (action.run() != null && action.shortcut().matches(key)) {
                action.run().run();
                return EventResult.HANDLED;
            }
        }
        if (key.hasCtrl() || key.hasAlt()) {
            return EventResult.UNHANDLED;
        }
        switch (key.code()) {
            case UP -> scroll(-1);
            case DOWN -> scroll(1);
            case PAGE_UP -> scroll(-page);
            case PAGE_DOWN -> scroll(page);
            case HOME -> top = 0;
            case END -> top = last;
            default -> {
                return EventResult.UNHANDLED;
            }
        }
        return EventResult.HANDLED;
    }

    private void scroll(int lines) {
        top = Math.max(0, Math.min(last, top + lines));
    }

    private List<Line> lines(int width, int height) {
        int longest = 0;
        for (Part part : parts) {
            if (part instanceof Value value) {
                longest = Math.max(longest, DisplayText.width(DisplayText.clean(value.label())));
            }
        }
        int start = Math.min(longest, width / 3) + 2;
        List<Line> lines = new ArrayList<>();
        for (Part part : parts) {
            switch (part) {
                case Note note -> add(lines, DisplayText.wrapWords(DisplayText.clean(note.text()), width));
                case Picture picture -> {
                    QrCode code = picture.code();
                    if (code.columns() <= width && code.lines() <= height) {
                        for (int i = 0; i < code.lines(); i++) {
                            lines.add(new Line(code.line(i), true));
                        }
                    } else {
                        add(lines, DisplayText.wrapWords("The QR code does not fit: it needs %dx%d, there is %dx%d"
                                .formatted(code.columns(), code.lines(), width, height), width));
                    }
                }
                case Value value -> {
                    String label = DisplayText.clean(value.label());
                    String text = DisplayText.clean(value.text());
                    int labelWidth = DisplayText.width(label);
                    if (labelWidth + 2 <= start && DisplayText.width(text) <= width - start) {
                        lines.add(new Line(label + " ".repeat(start - labelWidth) + text, false));
                    } else {
                        add(lines, DisplayText.wrap(label, width));
                        add(lines, DisplayText.wrap(text, width));
                    }
                }
            }
        }
        return lines;
    }

    private void add(List<Line> lines, List<String> texts) {
        texts.forEach(text -> lines.add(new Line(text, false)));
    }

    private class TextElement extends StyledElement<TextElement> {

        @Override
        public Size preferredSize(int availableWidth, int availableHeight, RenderContext context) {
            return Size.of(Math.max(0, availableWidth), Math.max(1, availableHeight));
        }

        @Override
        protected void renderContent(Frame frame, Rect area, RenderContext context) {
            List<Line> lines = lines(area.width(), area.height());
            page = Math.max(1, area.height());
            last = Math.max(0, lines.size() - area.height());
            top = Math.min(top, last);
            for (int i = 0; i < area.height() && top + i < lines.size(); i++) {
                Line line = lines.get(top + i);
                frame.buffer().setString(area.x(), area.y() + i, line.text(),
                        line.picture() ? PICTURE : context.currentStyle());
            }
        }
    }
}
