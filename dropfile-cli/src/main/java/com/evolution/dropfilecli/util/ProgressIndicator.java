package com.evolution.dropfilecli.util;

public class ProgressIndicator {

    private final String[] frames;

    private int currentFrameIndex = 0;

    public ProgressIndicator(String message) {
        this.frames = new String[]{"%s /".formatted(message), "%s -".formatted(message), "%s \\".formatted(message), "%s |".formatted(message)};
    }

    public String getProgressIndicator() {
        String currentFrame = frames[currentFrameIndex];

        currentFrameIndex = (currentFrameIndex + 1) % frames.length;

        return currentFrame;
    }
}
