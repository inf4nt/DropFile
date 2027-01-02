package com.evolution.dropfiletui.daemon;

/** A call of the daemon failed. */
public class DaemonException extends Exception {

    public enum Kind {
        /** The daemon cannot be used at all. */
        UNAVAILABLE,
        /** The daemon answered with a reason. */
        REFUSED,
        TIMEOUT,
        UNEXPECTED
    }

    private final Kind kind;

    public DaemonException(Kind kind, String message, Throwable cause) {
        super(message, cause);
        this.kind = kind;
    }

    public Kind kind() {
        return kind;
    }
}
