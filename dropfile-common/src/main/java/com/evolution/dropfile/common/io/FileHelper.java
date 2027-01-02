package com.evolution.dropfile.common.io;

import com.evolution.dropfile.common.ThrowableUtils;
import com.evolution.dropfile.common.function.OutputStreamConsumer;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.channels.ReadableByteChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;

public class FileHelper {

    private static final String SHA256 = "SHA-256";

    public static final int DEFAULT_BUFFER_SIZE = 16384;

    public void transferTo(Path sourceTransferFrom, OutputStream outputStreamArgumentTransferTo) throws IOException {
        Objects.requireNonNull(sourceTransferFrom, "sourceTransferFrom");
        Objects.requireNonNull(outputStreamArgumentTransferTo, "outputStreamArgumentTransferTo");

        try (FileChannel fileChannel = FileChannel.open(sourceTransferFrom, StandardOpenOption.READ)) {
            InterruptibleOutputStream transferToOutputStream = InterruptibleOutputStream.stream(
                    CloseShieldOutputStream.stream(outputStreamArgumentTransferTo)
            );
            Throwable failure = null;
            try {
                long expectedSize = fileChannel.size();
                long transferred = 0;
                ByteBuffer byteBuffer = ByteBuffer.allocate((int) Math.min(DEFAULT_BUFFER_SIZE, expectedSize));

                while (true) {
                    if (transferred >= expectedSize) {
                        break;
                    }

                    byteBuffer.clear();
                    byteBuffer.limit((int) Math.min(byteBuffer.capacity(), expectedSize - transferred));
                    int read = fileChannel.read(byteBuffer);
                    if (read <= 0) {
                        break;
                    }
                    byteBuffer.flip();

                    transferToOutputStream.write(byteBuffer.array(), byteBuffer.position(), byteBuffer.remaining());
                    transferred = transferred + read;
                }

                if (transferred != expectedSize) {
                    throw new IOException(String.format(
                            "Concurrent modification detected: Expected to transfer %d bytes, but read %d bytes from %s",
                            expectedSize, transferred, sourceTransferFrom
                    ));
                }
            } catch (Throwable throwable) {
                failure = throwable;
            }

            // Both run, also after a failure. The first failure stays the primary one.
            // A stream may throw one and the same exception object twice.
            try {
                transferToOutputStream.flush();
            } catch (Throwable throwable) {
                if (failure == null) {
                    failure = throwable;
                } else if (failure != throwable) {
                    failure.addSuppressed(throwable);
                }
            }
            try {
                transferToOutputStream.close();
            } catch (Throwable throwable) {
                if (failure == null) {
                    failure = throwable;
                } else if (failure != throwable) {
                    failure.addSuppressed(throwable);
                }
            }

            if (failure != null) {
                throw ThrowableUtils.rethrowIOException(failure);
            }
        }
    }

    public void write(InputStream sourceInputStream,
                      FileChannel fileChannelWriteTo,
                      long position,
                      long size) throws IOException {
        Objects.requireNonNull(sourceInputStream, "sourceInputStream");
        Objects.requireNonNull(fileChannelWriteTo, "fileChannelWriteTo");
        if (position < 0) {
            throw new IllegalArgumentException("Position cannot be negative, got: %d".formatted(position));
        }
        if (size <= 0) {
            throw new IllegalArgumentException("Size must be strictly positive, got: %d".formatted(size));
        }

        ByteBuffer byteBuffer = ByteBuffer.allocate((int) Math.min(DEFAULT_BUFFER_SIZE, size));

        long offset = position;
        long remaining = size;

        try (ReadableByteChannel readableByteChannel = Channels.newChannel(CloseShieldInputStream.stream(sourceInputStream))) {

            while (true) {
                if (remaining == 0) {
                    break;
                }
                if (remaining < 0) {
                    throw new IOException(String.format(
                            "Wrote more bytes than requested: remaining became negative (%d)",
                            remaining
                    ));
                }

                byteBuffer.clear();
                byteBuffer.limit((int) Math.min(byteBuffer.capacity(), remaining));
                int read = readableByteChannel.read(byteBuffer);
                if (read <= 0) {
                    break;
                }
                byteBuffer.flip();

                while (byteBuffer.hasRemaining()) {
                    int byteBufferRemaining = byteBuffer.remaining();

                    int written = fileChannelWriteTo.write(byteBuffer, offset);

                    if (written > byteBufferRemaining) {
                        throw new IOException(String.format(
                                "FileChannel.write reported writing %d bytes from a buffer that only had %d remaining",
                                written, byteBufferRemaining
                        ));
                    }

                    if (written <= 0) {
                        throw new EOFException(String.format(
                                "Premature EOF: Failed to transfer entire file content. Expected %d bytes, but was missing %d bytes",
                                size, remaining
                        ));
                    }

                    remaining = remaining - written;
                    offset = offset + written;
                }
            }
        }

        if (remaining > 0) {
            throw new EOFException(String.format(
                    "Premature EOF: Failed to transfer entire file content. Expected %d bytes, but was missing %d bytes",
                    size, remaining
            ));
        }
    }

    public InputStream readStream(Path path, long skip, int take) throws IOException {
        Objects.requireNonNull(path, "path");
        if (take <= 0) {
            throw new IllegalArgumentException("Take must be strictly positive, got: %d".formatted(take));
        }
        long fileSize = Files.size(path);
        if (skip < 0 || skip >= fileSize) {
            throw new IllegalArgumentException("Invalid skip position: %d. File size: %d".formatted(skip, fileSize));
        }
        if (take > fileSize - skip) {
            throw new IllegalArgumentException(
                    "Range is outside the file: skip %d, take %d, file size %d".formatted(skip, take, fileSize));
        }

        FileChannel fileChannel = null;
        InputStream channelInputStream = null;
        try {
            fileChannel = FileChannel.open(path, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS);
            fileChannel.position(skip);
            channelInputStream = Channels.newInputStream(fileChannel);
            return new WatchdogInputStream(channelInputStream, take);
        } catch (Throwable throwable) {
            if (channelInputStream != null) {
                try {
                    channelInputStream.close();
                } catch (Throwable channelInputStreamThrowable) {
                    throwable.addSuppressed(channelInputStreamThrowable);
                }
            } else if (fileChannel != null) {
                try {
                    fileChannel.close();
                } catch (Throwable fileChannelThrowable) {
                    throwable.addSuppressed(fileChannelThrowable);
                }
            }
            throw ThrowableUtils.rethrowIOException(throwable);
        }
    }

    public void outputStreamConsumer(Path path, OutputStreamConsumer outputStreamConsumer) throws IOException {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(outputStreamConsumer, "outputStreamConsumer");

        try (FileChannel channel = FileChannel.open(
                path,
                StandardOpenOption.WRITE,
                StandardOpenOption.TRUNCATE_EXISTING);
             OutputStream out = Channels.newOutputStream(channel)) {
            outputStreamConsumer.accept(CloseShieldOutputStream.stream(out));
            out.flush();
            channel.force(true);
        }
    }

    public String sha256(Path path) throws NoSuchAlgorithmException, IOException {
        Objects.requireNonNull(path, "path");

        MessageDigest digest = MessageDigest.getInstance(SHA256);

        OutputStream digestOutputStream = InterruptibleOutputStream.stream(
                new OutputStream() {
                    @Override
                    public void write(int b) {
                        digest.update((byte) b);
                    }

                    @Override
                    public void write(byte[] b, int off, int len) {
                        digest.update(b, off, len);
                    }
                }
        );

        try (FileChannel channel = FileChannel.open(path, StandardOpenOption.READ)) {
            long transferred = 0;
            long expectedSize = channel.size();

            ByteBuffer byteBuffer = ByteBuffer.allocate((int) Math.min(DEFAULT_BUFFER_SIZE, expectedSize));

            while (true) {
                if (transferred >= expectedSize) {
                    break;
                }

                byteBuffer.clear();
                byteBuffer.limit((int) Math.min(byteBuffer.capacity(), expectedSize - transferred));
                int read = channel.read(byteBuffer);
                if (read <= 0) {
                    break;
                }
                byteBuffer.flip();

                digestOutputStream.write(byteBuffer.array(), byteBuffer.position(), byteBuffer.remaining());
                transferred = transferred + read;
            }
            digestOutputStream.flush();

            // The size of the open file, not of the path: the file at the path may have been replaced.
            long actualSize = channel.size();
            if (transferred != expectedSize || actualSize != expectedSize) {
                throw new IOException(String.format(
                        "Concurrent modification detected: size at start %d, size now %d, hashed %d bytes of %s",
                        expectedSize, actualSize, transferred, path
                ));
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }
}
