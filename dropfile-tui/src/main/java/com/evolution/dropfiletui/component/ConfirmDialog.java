package com.evolution.dropfiletui.component;

import com.evolution.dropfiletui.text.DisplayText;
import dev.tamboui.layout.Size;
import dev.tamboui.toolkit.Toolkit;

import java.util.List;

/** A question with "No" and "Yes"; "No" has the focus. */
public class ConfirmDialog extends Dialog {

    private static final String NO = "dialog-no";

    private static final String YES = "dialog-yes";

    private static final int MAX_NAMES = 5;

    private final ScreenStack screens;

    private final String question;

    private final List<String> names;

    private final int hiddenByFilter;

    private final Runnable onYes;

    public ConfirmDialog(ScreenStack screens, String title, String question, List<String> names, int hiddenByFilter,
                         Runnable onYes) {
        super(title);
        this.screens = screens;
        this.question = question;
        this.names = names;
        this.hiddenByFilter = hiddenByFilter;
        this.onYes = onYes;
    }

    @Override
    protected dev.tamboui.toolkit.elements.Column content(Size size) {
        List<String> questionLines = DisplayText.wrapWords(DisplayText.clean(question), size.width());
        boolean counted = names.size() > 1 || hiddenByFilter > 0;
        int fixed = questionLines.size() + (counted ? 1 : 0) + 1;
        int room = size.height() - fixed - 1;
        int shown = Math.min(names.size(), MAX_NAMES);
        while (shown > 1 && shown + (names.size() > shown ? 1 : 0) > room) {
            shown--;
        }
        boolean more = names.size() > shown;
        boolean blank = room >= shown + (more ? 1 : 0);
        // on the lowest terminal the line "and N more" goes: the line with the numbers says how many there are
        if (more && counted && size.height() < fixed + shown + 1) {
            more = false;
        }
        Lines lines = new Lines().addAll(questionLines);
        if (counted) {
            String numbers = names.size() + " in total";
            if (hiddenByFilter > 0) {
                numbers += ", " + hiddenByFilter + " hidden by the filter";
            }
            lines.addAll(DisplayText.wrapWords(numbers, size.width()));
        }
        for (String name : names.subList(0, shown)) {
            lines.add("  " + DisplayText.fitMiddle(DisplayText.clean(name), size.width() - 2));
        }
        if (more) {
            lines.add("  and " + (names.size() - shown) + " more");
        }
        if (blank) {
            lines.add("");
        }
        return Toolkit.column(
                lines.length(lines.count()),
                Toolkit.row(new Button(NO, "No").length(6), new Button(YES, "Yes").length(7)).spacing(2).length(1));
    }

    @Override
    public String focus() {
        return NO;
    }

    @Override
    public List<Action> actions() {
        boolean yes = screens.focus().isOn(YES);
        return List.of(
                new Action(Shortcut.OPEN, yes ? "yes" : "no", true, () -> answer(screens.focus().isOn(YES))),
                Action.hint(Shortcut.NEXT, "other button"),
                new Action(Shortcut.BACK, "no", true, () -> answer(false)));
    }

    private void answer(boolean yes) {
        screens.close(this);
        if (yes) {
            onYes.run();
        }
    }
}
