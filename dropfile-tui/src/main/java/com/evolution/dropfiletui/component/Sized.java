package com.evolution.dropfiletui.component;

import dev.tamboui.layout.Rect;
import dev.tamboui.layout.Size;
import dev.tamboui.terminal.Frame;
import dev.tamboui.toolkit.element.Element;
import dev.tamboui.toolkit.element.RenderContext;
import dev.tamboui.toolkit.element.StyledElement;

import java.util.function.Function;

/** An element whose content depends on the space that it gets. */
public class Sized extends StyledElement<Sized> {

    private final Function<Size, Element> content;

    private int preferredRows;

    public Sized(Function<Size, Element> content) {
        this.content = content;
    }

    /** The height that a dialog counts with, which takes the height of its box from its content. */
    public Sized rows(int rows) {
        this.preferredRows = rows;
        return this;
    }

    @Override
    public dev.tamboui.toolkit.element.Size preferredSize(int availableWidth, int availableHeight,
                                                          RenderContext context) {
        return preferredRows == 0
                ? dev.tamboui.toolkit.element.Size.UNKNOWN
                : dev.tamboui.toolkit.element.Size.of(Math.max(0, availableWidth), preferredRows);
    }

    @Override
    protected void renderContent(Frame frame, Rect area, RenderContext context) {
        context.renderChild(content.apply(new Size(area.width(), area.height())), frame, area);
    }
}
