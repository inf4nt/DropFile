package com.evolution.dropfiletui.screen;

import com.evolution.dropfiletui.app.UiContext;
import com.evolution.dropfiletui.component.DetailsView;
import dev.tamboui.toolkit.element.Element;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.Callable;

/** A section that shows the values of one object. */
public abstract class InfoScreen<D> extends LiveScreen<D> {

    private final DetailsView view = new DetailsView(List::of);

    private D data;

    protected InfoScreen(String title, UiContext ui, Failures failures, Duration period, Callable<D> load) {
        super(title, ui, failures, period, load);
        view.show(List.of(new DetailsView.Note("Loading...")));
    }

    /** An empty list shows hint(). */
    protected abstract List<DetailsView.Part> parts(D data);

    protected abstract String hint();

    protected D data() {
        return data;
    }

    @Override
    protected void show(D loaded) {
        data = loaded;
        List<DetailsView.Part> parts = parts(loaded);
        view.show(parts.isEmpty() ? List.of(new DetailsView.Note(hint())) : parts);
    }

    @Override
    protected void showError(String message) {
        view.show(List.of(new DetailsView.Note("Error: " + message)));
    }

    @Override
    public String focus() {
        return DetailsView.TEXT;
    }

    @Override
    public Element element(boolean active) {
        return view.element(active);
    }
}
