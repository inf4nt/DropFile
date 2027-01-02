package com.evolution.dropfiletui.component;

import dev.tamboui.layout.Rect;
import dev.tamboui.style.Style;
import dev.tamboui.terminal.Frame;
import dev.tamboui.toolkit.element.RenderContext;
import dev.tamboui.toolkit.element.Size;
import dev.tamboui.toolkit.element.StyledElement;

import java.util.ArrayList;
import java.util.List;

/**
 * Lines of text drawn as they are, one per row, each with its own style. Used where the Toolkit text
 * would not give a known height: notes and questions of dialogs, and the rows of the tables.
 */
public class Lines extends StyledElement<Lines> {

    private final List<String> lines = new ArrayList<>();

    private final List<Style> styles = new ArrayList<>();

    public Lines add(String line) {
        return add(line, Style.EMPTY);
    }

    public Lines add(String line, Style style) {
        lines.add(line);
        styles.add(style);
        return this;
    }

    public Lines addAll(List<String> more) {
        more.forEach(this::add);
        return this;
    }

    public int count() {
        return lines.size();
    }

    @Override
    public Size preferredSize(int availableWidth, int availableHeight, RenderContext context) {
        return Size.of(Math.max(0, availableWidth), Math.max(1, lines.size()));
    }

    @Override
    protected void renderContent(Frame frame, Rect area, RenderContext context) {
        for (int i = 0; i < lines.size() && i < area.height(); i++) {
            frame.buffer().setString(area.x(), area.y() + i, lines.get(i),
                    context.currentStyle().patch(styles.get(i)));
        }
    }
}
