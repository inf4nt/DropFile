package com.evolution.dropfiletui.component;

import com.evolution.dropfiletui.text.DisplayText;
import dev.tamboui.layout.Size;
import dev.tamboui.style.Style;
import dev.tamboui.toolkit.Toolkit;
import dev.tamboui.toolkit.elements.ListElement;
import dev.tamboui.widgets.common.ScrollBarPolicy;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;

/** Notes and a list of options. */
public class ChoiceDialog extends Dialog {

    private static final String OPTIONS = "options";

    private final ScreenStack screens;

    private final List<String> notes;

    private final List<String> options;

    private final IntConsumer onChosen;

    private final ListElement<?> list;

    private int listWidth = -1;

    public ChoiceDialog(ScreenStack screens, String title, List<String> notes, List<String> options, int initial,
                        IntConsumer onChosen) {
        super(title);
        this.screens = screens;
        this.notes = notes;
        this.options = options;
        this.onChosen = onChosen;
        this.list = Toolkit.list()
                .id(OPTIONS)
                .focusable()
                .autoScroll()
                .selected(Math.max(0, Math.min(initial, options.size() - 1)))
                .highlightSymbol("")
                .highlightStyle(Style.EMPTY.reversed())
                .scrollbar(ScrollBarPolicy.AS_NEEDED);
    }

    @Override
    protected dev.tamboui.toolkit.elements.Column content(Size size) {
        List<String> noteLines = new ArrayList<>();
        for (String note : notes) {
            noteLines.addAll(DisplayText.wrapWords(DisplayText.clean(note), size.width()));
        }
        int height = Math.max(1, Math.min(options.size(), size.height() - noteLines.size()));
        int width = size.width() - (options.size() > height ? 1 : 0);
        if (width != listWidth) {
            listWidth = width;
            list.items(options.stream()
                    .map(option -> DisplayText.fitMiddle(DisplayText.clean(option), width))
                    .toList());
        }
        if (noteLines.isEmpty()) {
            return Toolkit.column(list.length(height));
        }
        return Toolkit.column(new Lines().addAll(noteLines).length(noteLines.size()), list.length(height));
    }

    @Override
    public String focus() {
        return OPTIONS;
    }

    @Override
    public List<Action> actions() {
        return List.of(
                new Action(Shortcut.OPEN, "choose", true, this::choose),
                new Action(Shortcut.BACK, "cancel", true, () -> screens.close(this)));
    }

    private void choose() {
        int chosen = list.selected();
        screens.close(this);
        if (chosen >= 0 && chosen < options.size()) {
            onChosen.accept(chosen);
        }
    }
}
