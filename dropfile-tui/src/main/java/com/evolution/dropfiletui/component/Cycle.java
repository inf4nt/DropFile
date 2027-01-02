package com.evolution.dropfiletui.component;

/** Which of several things is shown, for "next" and "previous" that go round. */
public class Cycle {

    private int position;

    public void next() {
        position++;
    }

    public void previous() {
        position--;
    }

    public int index(int size) {
        return size == 0 ? 0 : Math.floorMod(position, size);
    }
}
