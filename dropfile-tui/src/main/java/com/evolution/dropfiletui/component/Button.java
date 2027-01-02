package com.evolution.dropfiletui.component;

import dev.tamboui.layout.Rect;
import dev.tamboui.style.Style;
import dev.tamboui.terminal.Frame;
import dev.tamboui.toolkit.element.RenderContext;
import dev.tamboui.toolkit.element.Size;
import dev.tamboui.toolkit.element.StyledElement;
import dev.tamboui.toolkit.event.EventResult;
import dev.tamboui.tui.event.KeyCode;
import dev.tamboui.tui.event.KeyEvent;

/**
 * "[ label ]", reversed while it has the focus. The arrows move the focus like Tab and Shift+Tab; Enter is an
 * action of the screen. A key handler set with onKeyEvent sees the keys before that.
 */
public class Button extends StyledElement<Button> {

    private final String text;

    public Button(String id, String label) {
        this.text = "[ " + label + " ]";
        id(id);
        focusable();
    }

    @Override
    public Size preferredSize(int availableWidth, int availableHeight, RenderContext context) {
        return Size.of(text.length(), 1);
    }

    @Override
    protected void renderContent(Frame frame, Rect area, RenderContext context) {
        Style style = context.currentStyle();
        if (isFocusable() && context.isFocused(id())) {
            style = style.reversed();
        }
        frame.buffer().setString(area.x(), area.y(), text, style);
    }

    @Override
    public EventResult handleKeyEvent(KeyEvent event, boolean focused) {
        EventResult result = super.handleKeyEvent(event, focused);
        if (result.isHandled() || !focused || event.hasCtrl() || event.hasAlt()) {
            return result;
        }
        if (event.code() == KeyCode.LEFT || event.code() == KeyCode.UP) {
            return EventResult.FOCUS_PREVIOUS;
        }
        if (event.code() == KeyCode.RIGHT || event.code() == KeyCode.DOWN) {
            return EventResult.FOCUS_NEXT;
        }
        return result;
    }
}
