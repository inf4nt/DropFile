package com.evolution.dropfiletui.file;

import java.nio.file.Path;
import java.time.Instant;

/** One line of a folder. {@code size} is meaningful only for a file, {@code modified} may be null. */
public record FileEntry(Path path, String name, Kind kind, long size, Instant modified, boolean hidden) {

    /** Links are followed, so a link has the kind of what it points to. */
    public enum Kind {
        DIRECTORY, FILE, OTHER, BROKEN_LINK, NOT_READABLE
    }
}
