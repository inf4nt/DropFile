package com.evolution.dropfiletui.file;

import java.io.File;
import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;

/**
 * The part of the file system that the file picker reads, and the folder that it showed last. Everything
 * except {@code home}, {@code remember} and {@code resolve} blocks: only for background threads.
 */
public class LocalFiles {

    private static final int PROGRESS_STEP = 500;

    private final Path home;

    private final boolean termux;

    private volatile Path last;

    /** @param termux true when the environment variable TERMUX_VERSION is set */
    public LocalFiles(Path home, boolean termux) {
        this.home = home.toAbsolutePath();
        this.termux = termux;
    }

    /** True on Termux while the storage of the phone was not set up. */
    public boolean storageMissing() {
        return termux && !Files.exists(home.resolve("storage"));
    }

    public Path home() {
        return home;
    }

    public void remember(Path directory) {
        last = directory;
    }

    /** The folder that was shown last, or its nearest parent that exists, or the home folder. */
    public Path start() {
        for (Path path = last; path != null; path = path.getParent()) {
            if (Files.isDirectory(path)) {
                return path;
            }
        }
        return home;
    }

    /** The drives of Windows, the "/" of the other systems. */
    public List<FileEntry> drives() {
        List<FileEntry> drives = new ArrayList<>();
        for (Path root : FileSystems.getDefault().getRootDirectories()) {
            drives.add(new FileEntry(root, root.toString(), FileEntry.Kind.DIRECTORY, 0, null, false));
        }
        return drives;
    }

    /** @param progress the number of entries read so far, in steps of 500 */
    public List<FileEntry> read(Path directory, IntConsumer progress) throws IOException, InterruptedException {
        List<FileEntry> result = new ArrayList<>();
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(directory)) {
            for (Path entry : entries) {
                if (Thread.currentThread().isInterrupted()) {
                    throw new InterruptedException();
                }
                result.add(entry(entry));
                if (result.size() % PROGRESS_STEP == 0) {
                    progress.accept(result.size());
                }
            }
        } catch (DirectoryIteratorException e) {
            throw e.getCause();
        }
        return result;
    }

    private FileEntry entry(Path path) {
        String name = String.valueOf(path.getFileName());
        boolean hidden = hidden(path, name);
        try {
            BasicFileAttributes attributes = Files.readAttributes(path, BasicFileAttributes.class);
            FileEntry.Kind kind = attributes.isDirectory() ? FileEntry.Kind.DIRECTORY
                    : attributes.isRegularFile() ? FileEntry.Kind.FILE : FileEntry.Kind.OTHER;
            return new FileEntry(path, name, kind, attributes.isRegularFile() ? attributes.size() : 0,
                    attributes.lastModifiedTime().toInstant(), hidden);
        } catch (AccessDeniedException _) {
            return new FileEntry(path, name, FileEntry.Kind.NOT_READABLE, 0, null, hidden);
        } catch (IOException e) {
            boolean link = Files.isSymbolicLink(path);
            // a loop of links gives another exception than a missing target
            boolean broken = link && (e instanceof NoSuchFileException || Files.exists(path, LinkOption.NOFOLLOW_LINKS));
            return new FileEntry(path, name, broken ? FileEntry.Kind.BROKEN_LINK : FileEntry.Kind.NOT_READABLE,
                    0, null, hidden);
        }
    }

    private boolean hidden(Path path, String name) {
        try {
            return Files.isHidden(path);
        } catch (IOException _) {
            return name.startsWith(".");
        }
    }

    /**
     * What a person typed, as a path: "~" and "~/..." stand for the home folder, quotes around it are dropped,
     * anything relative is resolved against {@code base}.
     */
    public Path resolve(String text, Path base) throws InvalidPathException {
        String typed = unquote(text);
        if (typed.equals("~")) {
            return home;
        }
        if (typed.startsWith("~/") || typed.startsWith("~" + File.separator)) {
            return home.resolve(typed.substring(2)).normalize();
        }
        if (File.separatorChar == '\\' && typed.length() == 2 && typed.charAt(1) == ':') {
            typed += File.separator;
        }
        Path path = Path.of(typed);
        if (base != null) {
            path = base.resolve(path);
        }
        return path.toAbsolutePath().normalize();
    }

    private String unquote(String text) {
        if (text.length() > 1 && (text.startsWith("\"") && text.endsWith("\"")
                || text.startsWith("'") && text.endsWith("'"))) {
            return text.substring(1, text.length() - 1);
        }
        return text;
    }

    /** @param matches the number of names that begin like the typed one */
    public record Completion(String text, int matches) {
    }

    /** Completes the last name of the text to the longest start that all matching names share. */
    public Completion complete(String text, Path base) throws IOException, InvalidPathException {
        int slash = Math.max(text.lastIndexOf('/'), text.lastIndexOf(File.separatorChar));
        String head = text.substring(0, slash + 1);
        String prefix = text.substring(slash + 1);
        Path parent = head.isEmpty() ? base : resolve(head, base);
        if (parent == null) {
            return new Completion(text, 0);
        }
        List<Path> matches = new ArrayList<>();
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(parent)) {
            for (Path entry : entries) {
                String name = String.valueOf(entry.getFileName());
                if (name.startsWith(".") && !prefix.startsWith(".")) {
                    continue;
                }
                if (name.regionMatches(true, 0, prefix, 0, prefix.length())) {
                    matches.add(entry);
                }
            }
        } catch (DirectoryIteratorException e) {
            throw e.getCause();
        }
        if (matches.isEmpty()) {
            return new Completion(text, 0);
        }
        String common = String.valueOf(matches.getFirst().getFileName());
        for (Path match : matches) {
            common = commonStart(common, String.valueOf(match.getFileName()));
        }
        // names that differ only in case share less than was typed
        if (common.length() < prefix.length()) {
            common = prefix;
        }
        if (matches.size() == 1 && Files.isDirectory(matches.getFirst())) {
            common += parent.getFileSystem().getSeparator();
        }
        return new Completion(head + common, matches.size());
    }

    private String commonStart(String first, String second) {
        int length = 0;
        while (length < Math.min(first.length(), second.length())
                && Character.toLowerCase(first.charAt(length)) == Character.toLowerCase(second.charAt(length))) {
            length++;
        }
        return first.substring(0, length);
    }
}
