package com.evolution.dropfiletui.component;

import dev.tamboui.layout.Margin;
import dev.tamboui.layout.Size;
import dev.tamboui.toolkit.Toolkit;
import dev.tamboui.toolkit.element.Element;

/** A box in the middle of the screen, at most 60 columns wide; on a narrow terminal it takes the full width. */
public abstract class Dialog implements Screen {

    private static final int MAX_WIDTH = 60;

    private final String title;

    protected Dialog(String title) {
        this.title = title;
    }

    @Override
    public String title() {
        return title;
    }

    @Override
    public boolean overlay() {
        return true;
    }

    @Override
    public Element element(boolean active) {
        return new Sized(size -> {
            int width = Math.min(MAX_WIDTH, size.width());
            dev.tamboui.toolkit.elements.Column content =
                    content(new Size(Math.max(1, width - 4), Math.max(1, size.height() - 2)));
            return Toolkit.dialog(" " + title + " ", content.margin(Margin.horizontal(1))).width(width);
        });
    }

    /**
     * @param size the room for the content; the box is as high as its content, and at most as high as this
     */
    protected abstract dev.tamboui.toolkit.elements.Column content(Size size);
}
