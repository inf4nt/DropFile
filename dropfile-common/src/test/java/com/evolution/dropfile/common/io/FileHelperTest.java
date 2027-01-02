package com.evolution.dropfile.common.io;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;
import org.mockito.MockedStatic;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.channels.ClosedByInterruptException;
import java.nio.channels.ClosedChannelException;
import java.nio.channels.FileChannel;
import java.nio.channels.NonWritableChannelException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.emptyArray;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.hasItemInArray;
import static org.hamcrest.Matchers.instanceOf;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.sameInstance;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertThrowsExactly;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class FileHelperTest {

    @TempDir
    private Path tempDir;

    private FileHelper underTest;

    private Path numbers;

    @BeforeEach
    void before() {
        numbers = new File(
                Objects.requireNonNull(getClass().getClassLoader().getResource("numbers.txt")).getFile()
        ).toPath();
        underTest = new FileHelper();
    }

    @AfterEach
    void after() {
        Thread.interrupted();
    }

    @ParameterizedTest
    @ValueSource(ints = {
            0,
            1,
            FileHelper.DEFAULT_BUFFER_SIZE - 1,
            FileHelper.DEFAULT_BUFFER_SIZE,
            FileHelper.DEFAULT_BUFFER_SIZE + 1,
            3 * FileHelper.DEFAULT_BUFFER_SIZE
    })
    void transferTo_ShouldCopyEveryByte(int size) throws Exception {
        byte[] content = randomBytes(size);
        Path source = Files.write(tempDir.resolve("source"), content);
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        underTest.transferTo(source, out);

        assertThat(out.toByteArray(), is(content));
    }

    @Test
    void transferTo_ShouldNeverCloseTheCallersStream() throws Exception {
        Path source = Files.writeString(tempDir.resolve("source"), "content");

        AtomicBoolean closed = new AtomicBoolean();
        OutputStream out = new ByteArrayOutputStream() {
            @Override
            public void close() {
                closed.set(true);
            }
        };

        underTest.transferTo(source, out);

        assertThat(closed.get(), is(false));
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2})
    void transferTo_ShouldPropagateTheWriteFailure_AndWriteNothingAfterIt(int failingCall) throws Exception {
        byte[] content = randomBytes(5 * FileHelper.DEFAULT_BUFFER_SIZE);
        Path source = Files.write(tempDir.resolve("source"), content);
        IOException failure = new IOException("disk full");
        FailingOnceOutputStream out = new FailingOnceOutputStream(failingCall, failure);

        Throwable thrown = assertThrows(Throwable.class, () -> underTest.transferTo(source, out));
        assertThat(thrown, sameInstance(failure));

        // the stream works again after the failure, so only the transfer itself can stop the writes
        assertThat(out.writeCalls, is(failingCall));
        byte[] accepted = out.accepted.toByteArray();
        assertThat(accepted, is(Arrays.copyOf(content, accepted.length)));
        assertThat(accepted.length == 0, is(failingCall == 1));
    }

    @Test
    void transferTo_ShouldPropagateARuntimeExceptionOfTheOutput() throws Exception {
        Path source = Files.writeString(tempDir.resolve("source"), "content");
        IllegalStateException failure = new IllegalStateException("broken sink");
        OutputStream out = new OutputStream() {
            @Override
            public void write(int b) {
                throw failure;
            }
        };

        Throwable thrown = assertThrows(Throwable.class, () -> underTest.transferTo(source, out));
        assertThat(thrown, sameInstance(failure));
    }

    @ParameterizedTest
    @ValueSource(classes = {IllegalStateException.class, AssertionError.class})
    void transferTo_ShouldFlushTheCallersStream_AfterAnUncheckedWriteFailure(Class<? extends Throwable> type) throws Exception {
        Path source = Files.writeString(tempDir.resolve("source"), "content");
        Throwable failure = type == AssertionError.class
                ? new AssertionError("broken sink")
                : new IllegalStateException("broken sink");
        AtomicInteger flushes = new AtomicInteger();
        OutputStream out = new OutputStream() {
            @Override
            public void write(int b) {
                throw new UnsupportedOperationException();
            }

            @Override
            public void write(byte[] b, int off, int len) {
                if (failure instanceof Error error) {
                    throw error;
                }
                throw (RuntimeException) failure;
            }

            @Override
            public void flush() {
                flushes.incrementAndGet();
            }
        };

        Throwable thrown = assertThrows(Throwable.class, () -> underTest.transferTo(source, out));
        assertThat(thrown, sameInstance(failure));
        assertThat(flushes.get(), greaterThan(0));
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2})
    void transferTo_ShouldKeepTheWriteFailure_WhenAFlushThrowsARuntimeException(int failingCall) throws Exception {
        Path source = Files.writeString(tempDir.resolve("source"), "content");
        IOException writeFailure = new IOException("disk full");
        IllegalStateException flushFailure = new IllegalStateException("broken flush");
        AtomicInteger flushes = new AtomicInteger();
        OutputStream out = new OutputStream() {
            @Override
            public void write(int b) throws IOException {
                throw writeFailure;
            }

            @Override
            public void write(byte[] b, int off, int len) throws IOException {
                throw writeFailure;
            }

            @Override
            public void flush() {
                if (flushes.incrementAndGet() == failingCall) {
                    throw flushFailure;
                }
            }
        };

        Throwable thrown = assertThrows(Throwable.class, () -> underTest.transferTo(source, out));
        assertThat(thrown, sameInstance(writeFailure));
        assertThat(thrown.getSuppressed(), hasItemInArray(flushFailure));
    }

    @Test
    void transferTo_ShouldThrow_WhenTheFileIsTruncatedDuringTheTransfer() throws Exception {
        Path source = Files.write(tempDir.resolve("source"), randomBytes(3 * FileHelper.DEFAULT_BUFFER_SIZE));
        AtomicInteger flushes = new AtomicInteger();
        OutputStream out = new OutputStream() {
            @Override
            public void write(int b) {
                throw new UnsupportedOperationException();
            }

            @Override
            public void write(byte[] b, int off, int len) throws IOException {
                try (FileChannel channel = FileChannel.open(source, StandardOpenOption.WRITE)) {
                    channel.truncate(FileHelper.DEFAULT_BUFFER_SIZE);
                }
            }

            @Override
            public void flush() {
                flushes.incrementAndGet();
            }
        };

        IOException thrown = assertThrowsExactly(IOException.class, () -> underTest.transferTo(source, out));
        assertThat(thrown.getMessage(), is("Concurrent modification detected: Expected to transfer %d bytes, but read %d bytes from %s".formatted(3 * FileHelper.DEFAULT_BUFFER_SIZE, FileHelper.DEFAULT_BUFFER_SIZE, source)));
        assertThat(flushes.get(), greaterThan(0));
    }

    @Test
    void transferTo_ShouldSendTheSizeItStartedWith_WhenTheFileGrowsInTheMiddleOfAChunk() throws Exception {
        byte[] content = randomBytes(FileHelper.DEFAULT_BUFFER_SIZE + 10);
        Path source = Files.write(tempDir.resolve("source"), content);
        ByteArrayOutputStream captured = new ByteArrayOutputStream();
        OutputStream out = onFirstWrite(
                () -> {
                    byte[] bytes = randomBytes(2 * FileHelper.DEFAULT_BUFFER_SIZE);
                    Files.write(source, bytes, StandardOpenOption.APPEND);
                },
                captured
        );

        underTest.transferTo(source, out);

        assertThat(captured.toByteArray(), is(content));
    }

    @Test
    void transferTo_ShouldStopAtTheSizeItStartedWith_WhenTheFileGrowsOnAChunkBoundary() throws Exception {
        byte[] content = randomBytes(FileHelper.DEFAULT_BUFFER_SIZE);
        Path source = Files.write(tempDir.resolve("source"), content);
        ByteArrayOutputStream captured = new ByteArrayOutputStream();
        OutputStream out = onFirstWrite(() -> Files.write(source, randomBytes(FileHelper.DEFAULT_BUFFER_SIZE), StandardOpenOption.APPEND), captured);

        underTest.transferTo(source, out);

        assertThat(captured.toByteArray(), is(content));
    }

    @Test
    void transferTo_ShouldThrowAndWriteNothing_WhenTheSourceDoesNotExist() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        assertThrows(NoSuchFileException.class, () -> underTest.transferTo(tempDir.resolve("missing"), out));
        assertThat(out.size(), is(0));
    }

    @Test
    void transferTo_ShouldThrow_WhenTheSourceIsADirectory() throws Exception {
        Path directory = Files.createDirectory(tempDir.resolve("directory"));

        assertThrows(IOException.class, () -> underTest.transferTo(directory, new ByteArrayOutputStream()));
    }

    @Test
    void transferTo_ShouldThrowAndWriteNothing_WhenTheThreadIsAlreadyInterrupted() throws Exception {
        Path source = Files.writeString(tempDir.resolve("source"), "content");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Thread.currentThread().interrupt();

        assertThrows(ClosedByInterruptException.class, () -> underTest.transferTo(source, out));

        assertThat(out.size(), is(0));
        assertThat(Thread.currentThread().isInterrupted(), is(true));
    }

    @Test
    void transferTo_ShouldStop_WhenInterruptedBetweenChunks() throws Exception {
        Path source = Files.write(tempDir.resolve("source"), randomBytes(5 * FileHelper.DEFAULT_BUFFER_SIZE));
        ByteArrayOutputStream captured = new ByteArrayOutputStream();
        OutputStream out = onFirstWrite(() -> Thread.currentThread().interrupt(), captured);

        assertThrows(ClosedByInterruptException.class, () -> underTest.transferTo(source, out));

        assertThat(captured.size(), is(FileHelper.DEFAULT_BUFFER_SIZE));
        assertThat(Thread.currentThread().isInterrupted(), is(true));
    }

    @ParameterizedTest
    @ValueSource(ints = {100, FileHelper.DEFAULT_BUFFER_SIZE})
    void transferTo_ShouldThrow_WhenInterruptedDuringTheLastChunk(int size) throws Exception {
        Path source = Files.write(tempDir.resolve("source"), randomBytes(size));
        ByteArrayOutputStream captured = new ByteArrayOutputStream();
        OutputStream out = onFirstWrite(() -> Thread.currentThread().interrupt(), captured);

        IOException thrown = assertThrows(IOException.class, () -> underTest.transferTo(source, out));
        assertThat(thrown.getCause(), instanceOf(InterruptedException.class));

        assertThat(captured.size(), is(size));
        assertThat(Thread.currentThread().isInterrupted(), is(true));
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 100, 3 * FileHelper.DEFAULT_BUFFER_SIZE})
    void transferTo_ShouldFlushTheCallersStream_AfterTheLastByte(int size) throws Exception {
        Path source = Files.write(tempDir.resolve("source"), randomBytes(size));
        List<Integer> bytesAtFlush = new ArrayList<>();
        ByteArrayOutputStream out = new ByteArrayOutputStream() {
            @Override
            public void flush() {
                bytesAtFlush.add(size());
            }
        };

        underTest.transferTo(source, out);

        assertThat(bytesAtFlush, not(empty()));
        assertThat(bytesAtFlush, everyItem(is(size)));
    }

    @Test
    void transferTo_ShouldPropagateTheFlushFailure() throws Exception {
        Path source = Files.writeString(tempDir.resolve("source"), "content");
        IOException failure = new IOException("flush failed");
        OutputStream out = new ByteArrayOutputStream() {
            @Override
            public void flush() throws IOException {
                throw failure;
            }
        };

        Throwable thrown = assertThrows(Throwable.class, () -> underTest.transferTo(source, out));
        assertThat(thrown, sameInstance(failure));
    }

    @Test
    void transferTo_ShouldFlushTheCallersStream_AfterAWriteFailure() throws Exception {
        Path source = Files.writeString(tempDir.resolve("source"), "content");
        AtomicInteger flushes = new AtomicInteger();
        IOException failure = new IOException("disk full");
        OutputStream out = new OutputStream() {
            @Override
            public void write(int b) throws IOException {
                throw failure;
            }

            @Override
            public void flush() {
                flushes.incrementAndGet();
            }
        };

        Throwable thrown = assertThrows(Throwable.class, () -> underTest.transferTo(source, out));
        assertThat(thrown, sameInstance(failure));
        assertThat(flushes.get(), greaterThan(0));
    }

    @Test
    void transferTo_ShouldNotWrite_WhenTheInterruptArrivesBetweenReadAndWrite() throws Exception {
        Path source = tempDir.resolve("source");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        FileChannel channel = mock(FileChannel.class);
        when(channel.size()).thenReturn(10L);
        when(channel.read(any(ByteBuffer.class))).thenAnswer(invocation -> {
            invocation.<ByteBuffer>getArgument(0).put(new byte[10]);
            Thread.currentThread().interrupt();
            return 10;
        });

        try (MockedStatic<FileChannel> fileChannels = mockStatic(FileChannel.class)) {
            fileChannels.when(() -> FileChannel.open(source, StandardOpenOption.READ)).thenReturn(channel);

            IOException thrown = assertThrows(IOException.class, () -> underTest.transferTo(source, out));
            assertThat(thrown.getCause(), instanceOf(InterruptedException.class));
        }
        assertThat(out.size(), is(0));
    }

    @Test
    @Timeout(value = 10, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void transferTo_ShouldThrow_WhenAReadReturnsNothing() throws Exception {
        Path source = tempDir.resolve("source");
        FileChannel channel = mock(FileChannel.class);
        when(channel.size()).thenReturn(8L);
        when(channel.read(any(ByteBuffer.class))).thenReturn(0)
                .thenThrow(new AssertionError("read again after a read that returned nothing"));

        try (MockedStatic<FileChannel> fileChannels = mockStatic(FileChannel.class)) {
            fileChannels.when(() -> FileChannel.open(source, StandardOpenOption.READ)).thenReturn(channel);

            IOException thrown = assertThrowsExactly(IOException.class, () -> underTest.transferTo(source, new ByteArrayOutputStream()));
            assertThat(thrown.getMessage(), is("Concurrent modification detected: Expected to transfer 8 bytes, but read 0 bytes from %s".formatted(source)));
        }
        verify(channel).read(any(ByteBuffer.class));
    }

    @Test
    void transferTo_ShouldKeepReading_AfterAShortRead() throws Exception {
        Path source = tempDir.resolve("source");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        FileChannel channel = channelWithAShortRead();

        try (MockedStatic<FileChannel> fileChannels = mockStatic(FileChannel.class)) {
            fileChannels.when(() -> FileChannel.open(source, StandardOpenOption.READ)).thenReturn(channel);

            underTest.transferTo(source, out);
        }

        assertThat(new String(out.toByteArray()), is("abcdefgh"));
    }

    @Test
    void transferTo_ShouldThrow_WhenInterruptedDuringTheLastChunk_OfAnEmptyFile() throws Exception {
        Path source = tempDir.resolve("source");
        FileChannel channel = mock(FileChannel.class);
        when(channel.size()).thenAnswer(invocation -> {
            Thread.currentThread().interrupt();
            return 0L;
        });

        try (MockedStatic<FileChannel> fileChannels = mockStatic(FileChannel.class)) {
            fileChannels.when(() -> FileChannel.open(source, StandardOpenOption.READ)).thenReturn(channel);

            IOException thrown = assertThrows(IOException.class, () -> underTest.transferTo(source, new ByteArrayOutputStream()));
            assertThat(thrown.getCause(), instanceOf(InterruptedException.class));
        }
        assertThat(Thread.currentThread().isInterrupted(), is(true));
    }

    @Test
    void transferTo_ShouldPropagateAReadFailure_AfterTheFirstChunk() throws Exception {
        Path source = tempDir.resolve("source");
        IOException failure = new IOException("bad sector");
        FileChannel channel = mock(FileChannel.class);
        when(channel.size()).thenReturn(3L * FileHelper.DEFAULT_BUFFER_SIZE);
        when(channel.read(any(ByteBuffer.class)))
                .thenAnswer(invocation -> fill(invocation.getArgument(0), (byte) 'a'))
                .thenThrow(failure)
                .thenAnswer(invocation -> fill(invocation.getArgument(0), (byte) 'b'));
        List<Integer> bytesAtFlush = new ArrayList<>();
        ByteArrayOutputStream out = new ByteArrayOutputStream() {
            @Override
            public void flush() {
                bytesAtFlush.add(size());
            }
        };

        try (MockedStatic<FileChannel> fileChannels = mockStatic(FileChannel.class)) {
            fileChannels.when(() -> FileChannel.open(source, StandardOpenOption.READ)).thenReturn(channel);

            Throwable thrown = assertThrows(Throwable.class, () -> underTest.transferTo(source, out));
            assertThat(thrown, sameInstance(failure));
        }
        byte[] firstChunk = new byte[FileHelper.DEFAULT_BUFFER_SIZE];
        Arrays.fill(firstChunk, (byte) 'a');
        assertThat(out.toByteArray(), is(firstChunk));
        assertThat(bytesAtFlush, not(empty()));
        assertThat(bytesAtFlush, everyItem(is(FileHelper.DEFAULT_BUFFER_SIZE)));
        verify(channel).close();
    }

    @Test
    void transferTo_ShouldCloseTheFile_AfterSuccessAndAfterAFailure() throws Exception {
        Path source = tempDir.resolve("source");
        FileChannel successful = mock(FileChannel.class);
        FileChannel failing = mock(FileChannel.class);
        for (FileChannel channel : List.of(successful, failing)) {
            when(channel.size()).thenReturn(3L);
            when(channel.read(any(ByteBuffer.class)))
                    .thenAnswer(invocation -> fill(invocation.getArgument(0), (byte) 'a'));
        }
        IOException failure = new IOException("disk full");

        try (MockedStatic<FileChannel> fileChannels = mockStatic(FileChannel.class)) {
            fileChannels.when(() -> FileChannel.open(source, StandardOpenOption.READ)).thenReturn(successful);
            underTest.transferTo(source, new ByteArrayOutputStream());

            fileChannels.when(() -> FileChannel.open(source, StandardOpenOption.READ)).thenReturn(failing);
            Throwable thrown = assertThrows(Throwable.class, () -> underTest.transferTo(source, new FailingOnceOutputStream(1, failure)));
            assertThat(thrown, sameInstance(failure));
        }
        verify(successful).close();
        verify(failing).close();
    }

    @Test
    void transferTo_ShouldPropagateTheCloseFailureOfTheFile() throws Exception {
        Path source = tempDir.resolve("source");
        IOException failure = new IOException("close failed");
        FileChannel channel = mock(FileChannel.class);
        doThrow(failure).when(channel).close();

        try (MockedStatic<FileChannel> fileChannels = mockStatic(FileChannel.class)) {
            fileChannels.when(() -> FileChannel.open(source, StandardOpenOption.READ)).thenReturn(channel);

            Throwable thrown = assertThrows(Throwable.class, () -> underTest.transferTo(source, new ByteArrayOutputStream()));
            assertThat(thrown, sameInstance(failure));
        }
    }

    @Test
    void transferTo_ShouldSendTheSizeItStartedWith_WhenASmallFileGrowsAfterAShortRead() throws Exception {
        Path source = tempDir.resolve("source");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        FileChannel channel = mock(FileChannel.class);
        when(channel.size()).thenReturn(8L);
        when(channel.read(any(ByteBuffer.class)))
                .thenAnswer(invocation -> {
                    invocation.<ByteBuffer>getArgument(0).put("abc".getBytes());
                    return 3;
                })
                // the grown file fills whatever room the buffer has
                .thenAnswer(invocation -> fill(invocation.getArgument(0), (byte) 'z'));

        try (MockedStatic<FileChannel> fileChannels = mockStatic(FileChannel.class)) {
            fileChannels.when(() -> FileChannel.open(source, StandardOpenOption.READ)).thenReturn(channel);

            underTest.transferTo(source, out);
        }
        assertThat(new String(out.toByteArray()), is("abczzzzz"));
    }

    @Test
    void transferTo_ShouldHandleASizeAboveTheIntRange() throws Exception {
        Path source = tempDir.resolve("source");
        FileChannel channel = mock(FileChannel.class);
        when(channel.size()).thenReturn(3_000_000_000L);
        when(channel.read(any(ByteBuffer.class))).thenReturn(-1);

        try (MockedStatic<FileChannel> fileChannels = mockStatic(FileChannel.class)) {
            fileChannels.when(() -> FileChannel.open(source, StandardOpenOption.READ)).thenReturn(channel);

            IOException thrown = assertThrowsExactly(IOException.class, () -> underTest.transferTo(source, new ByteArrayOutputStream()));
            assertThat(thrown.getMessage(), containsString("Expected to transfer 3000000000 bytes"));
        }
    }

    @Test
    void transferTo_ShouldCloseACallersShield_WithoutClosingTheStreamUnderIt() throws Exception {
        Path source = Files.writeString(tempDir.resolve("source"), "content");
        AtomicInteger flushes = new AtomicInteger();
        TrackingOutputStream underlying = new TrackingOutputStream() {
            @Override
            public void flush() {
                flushes.incrementAndGet();
            }
        };
        CloseShieldOutputStream shield = CloseShieldOutputStream.stream(underlying);

        underTest.transferTo(source, shield);
        int flushesOfTheTransfer = flushes.get();
        shield.close();

        // a shield that is already closed does not flush again
        assertThat(flushesOfTheTransfer, greaterThan(0));
        assertThat(flushes.get(), is(flushesOfTheTransfer));
        assertThat(underlying.closed, is(false));
    }

    @Test
    void transferTo_ShouldKeepTheWriteFailure_WhenTheFlushAfterItFailsToo() throws Exception {
        Path source = Files.writeString(tempDir.resolve("source"), "content");
        IOException failure = new IOException("disk full");
        IOException flushFailure = new IOException("flush failed");
        OutputStream out = new OutputStream() {
            @Override
            public void write(int b) throws IOException {
                throw failure;
            }

            @Override
            public void flush() throws IOException {
                throw flushFailure;
            }
        };

        Throwable thrown = assertThrows(Throwable.class, () -> underTest.transferTo(source, out));
        assertThat(thrown, sameInstance(failure));
        assertThat(thrown.getSuppressed(), hasItemInArray(flushFailure));
    }

    @ParameterizedTest
    @ValueSource(ints = {100, 3 * FileHelper.DEFAULT_BUFFER_SIZE})
    void transferTo_ShouldNotFlush_WhenTheThreadIsInterrupted(int size) throws Exception {
        Path source = Files.write(tempDir.resolve("source"), randomBytes(size));
        AtomicInteger flushes = new AtomicInteger();
        ByteArrayOutputStream sink = new ByteArrayOutputStream() {
            @Override
            public void flush() {
                flushes.incrementAndGet();
            }
        };
        OutputStream out = new OutputStream() {
            @Override
            public void write(int b) {
                throw new UnsupportedOperationException();
            }

            @Override
            public void write(byte[] b, int off, int len) {
                sink.write(b, off, len);
                Thread.currentThread().interrupt();
            }

            @Override
            public void flush() {
                flushes.incrementAndGet();
            }
        };

        assertThrows(IOException.class, () -> underTest.transferTo(source, out));

        assertThat(flushes.get(), is(0));
    }

    @Test
    void transferTo_ShouldRejectNullArguments() throws Exception {
        Path source = Files.writeString(tempDir.resolve("source"), "content");
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        NullPointerException thrown = assertThrowsExactly(NullPointerException.class, () -> underTest.transferTo(null, out));
        assertThat(thrown.getMessage(), is("sourceTransferFrom"));
        NullPointerException thrown2 = assertThrowsExactly(NullPointerException.class, () -> underTest.transferTo(source, null));
        assertThat(thrown2.getMessage(), is("outputStreamArgumentTransferTo"));
        assertThat(out.size(), is(0));
    }

    @Test
    void transferTo_ShouldFollowASymbolicLink() throws Exception {
        Path link = symbolicLinkTo(Files.writeString(tempDir.resolve("source"), "content"));
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        underTest.transferTo(link, out);

        assertThat(new String(out.toByteArray()), is("content"));
    }

    @Test
    void transferTo_ShouldThrowTheFailureItself_WhenWriteAndFlushThrowTheSameException() throws Exception {
        Path source = Files.writeString(tempDir.resolve("source"), "content");
        // a stream with a sticky error: every call after the first failure reports the same exception
        IOException failure = new IOException("broken pipe");
        OutputStream out = new OutputStream() {
            @Override
            public void write(int b) throws IOException {
                throw failure;
            }

            @Override
            public void write(byte[] b, int off, int len) throws IOException {
                throw failure;
            }

            @Override
            public void flush() throws IOException {
                throw failure;
            }
        };

        Throwable thrown = assertThrows(Throwable.class, () -> underTest.transferTo(source, out));
        assertThat(thrown, sameInstance(failure));
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2, 3})
    void transferTo_ShouldThrowTheFailure_WhenOnlyOneFlushCallFails(int failingCall) throws Exception {
        Path source = Files.writeString(tempDir.resolve("source"), "content");
        IOException failure = new IOException("flush failed");
        AtomicInteger flushes = new AtomicInteger();
        OutputStream out = new ByteArrayOutputStream() {
            @Override
            public void flush() throws IOException {
                if (flushes.incrementAndGet() == failingCall) {
                    throw failure;
                }
            }
        };

        Throwable thrown = assertThrows(Throwable.class, () -> underTest.transferTo(source, out));
        assertThat(thrown, sameInstance(failure));
        assertThat(thrown.getSuppressed(), emptyArray());
    }

    @Test
    void transferTo_ShouldKeepTheFirstFlushFailure_WhenTheNextFlushFailsToo() throws Exception {
        Path source = Files.writeString(tempDir.resolve("source"), "content");
        IOException first = new IOException("first flush failed");
        IOException second = new IOException("second flush failed");
        AtomicInteger flushes = new AtomicInteger();
        OutputStream out = new ByteArrayOutputStream() {
            @Override
            public void flush() throws IOException {
                int call = flushes.incrementAndGet();
                if (call == 1) {
                    throw first;
                }
                if (call == 2) {
                    throw second;
                }
            }
        };

        Throwable thrown = assertThrows(Throwable.class, () -> underTest.transferTo(source, out));
        assertThat(thrown, sameInstance(first));
        assertThat(thrown.getSuppressed(), hasItemInArray(second));
    }

    // write

    @ParameterizedTest
    @ValueSource(ints = {1, FileHelper.DEFAULT_BUFFER_SIZE - 1, FileHelper.DEFAULT_BUFFER_SIZE, FileHelper.DEFAULT_BUFFER_SIZE + 1, 3 * FileHelper.DEFAULT_BUFFER_SIZE, 1_000_003})
    void write_ShouldWriteExactlyTheRequestedBytes(int size) throws Exception {
        byte[] content = randomBytes(size);
        Path target = tempDir.resolve("target");

        try (FileChannel channel = FileChannel.open(target, StandardOpenOption.WRITE, StandardOpenOption.CREATE)) {
            underTest.write(new ByteArrayInputStream(content), channel, 0, size);
        }

        assertThat(Files.readAllBytes(target), is(content));
    }

    @Test
    void write_ShouldWriteAtThePosition_AndKeepTheSurroundingBytesAndTheChannelPosition() throws Exception {
        Path target = Files.writeString(tempDir.resolve("target"), "0123456789");

        try (FileChannel channel = FileChannel.open(target, StandardOpenOption.WRITE, StandardOpenOption.CREATE)) {
            underTest.write(new ByteArrayInputStream("abc".getBytes()), channel, 4, 3);

            assertThat(channel.position(), is(0L));
        }

        assertThat(Files.readString(target), is("0123abc789"));
    }

    @Test
    void write_ShouldCollectSmallReads() throws Exception {
        byte[] content = randomBytes(FileHelper.DEFAULT_BUFFER_SIZE + 100);
        Path target = tempDir.resolve("target");
        InputStream sevenBytesAtATime = new ByteArrayInputStream(content) {
            @Override
            public synchronized int read(byte[] b, int off, int len) {
                return super.read(b, off, Math.min(len, 7));
            }
        };

        try (FileChannel channel = FileChannel.open(target, StandardOpenOption.WRITE, StandardOpenOption.CREATE)) {
            underTest.write(sevenBytesAtATime, channel, 0, content.length);
        }

        assertThat(Files.readAllBytes(target), is(content));
    }

    @Test
    void write_ShouldNotReadPastTheLastByte_WhenTheInputHasNotEndedYet() throws Exception {
        // a network stream that would block, or fail, if it were asked for its end
        InputStream input = new ByteArrayInputStream(randomBytes(100)) {
            @Override
            public synchronized int read(byte[] b, int off, int len) {
                if (available() == 0) {
                    throw new AssertionError("read after the last requested byte");
                }
                return super.read(b, off, len);
            }
        };

        try (FileChannel channel = FileChannel.open(tempDir.resolve("target"), StandardOpenOption.WRITE, StandardOpenOption.CREATE)) {
            underTest.write(input, channel, 0, 100);
        }
    }

    @ParameterizedTest
    @ValueSource(longs = {0, -1, Long.MIN_VALUE})
    void write_ShouldThrow_BeforeReading_WhenTheSizeIsNotPositive(long size) {
        InputStream input = mock(InputStream.class);
        FileChannel channel = mock(FileChannel.class);

        IllegalArgumentException thrown = assertThrowsExactly(IllegalArgumentException.class, () -> underTest.write(input, channel, 5, size));
        assertThat(thrown.getMessage(), is("Size must be strictly positive, got: %d".formatted(size)));
        verifyNoInteractions(input, channel);
    }

    @Test
    void write_ShouldTakeOnlyTheRequestedBytes_WhenTheInputIsLongerThanTheSize() throws Exception {
        // the first ten bytes are this chunk, the rest is a neighbour that is already downloaded
        Path target = Files.writeString(tempDir.resolve("target"), "0000000000NEIGHBOUR!");
        InputStream longer = new ByteArrayInputStream("aaaaaaaaaaXXXXX".getBytes());

        try (FileChannel channel = FileChannel.open(target, StandardOpenOption.WRITE, StandardOpenOption.CREATE)) {
            underTest.write(longer, channel, 0, 10);
        }

        assertThat(Files.readString(target), is("aaaaaaaaaaNEIGHBOUR!"));
        assertThat(new String(longer.readAllBytes()), is("XXXXX"));
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1, FileHelper.DEFAULT_BUFFER_SIZE, FileHelper.DEFAULT_BUFFER_SIZE + 1})
    void write_ShouldThrow_WhenTheInputEndsEarly(int available) throws Exception {
        byte[] content = randomBytes(available);
        Path target = tempDir.resolve("target");
        int size = available + 10;

        try (FileChannel channel = FileChannel.open(target, StandardOpenOption.WRITE, StandardOpenOption.CREATE)) {
            EOFException thrown = assertThrowsExactly(EOFException.class, () -> underTest.write(new ByteArrayInputStream(content), channel, 0, size));
            assertThat(thrown.getMessage(), is("Premature EOF: Failed to transfer entire file content. Expected %d bytes, but was missing 10 bytes".formatted(size)));
        }

        assertThat(Files.readAllBytes(target), is(content));
    }

    @Test
    void write_ShouldPropagateTheReadFailure_WhenTheInputFailsOnceAfterSomeBytes() throws Exception {
        // AUDIT.md 4.5: FileChannel.transferFrom swallowed such a failure, so the chunk was never retried
        IOException failure = new IOException("connection reset");
        InputStream input = new InputStream() {
            private int calls;

            @Override
            public int read() {
                throw new UnsupportedOperationException();
            }

            @Override
            public int read(byte[] b, int off, int len) throws IOException {
                calls++;
                if (calls == 2) {
                    throw failure;
                }
                int length = Math.min(100, len);
                Arrays.fill(b, off, off + length, (byte) 'a');
                return length;
            }

            @Override
            public int available() {
                // nothing more is buffered after the first piece, so the next read is a separate one
                return calls == 0 ? 100 : 0;
            }
        };

        try (FileChannel channel = FileChannel.open(tempDir.resolve("target"), StandardOpenOption.WRITE, StandardOpenOption.CREATE)) {
            Throwable thrown = assertThrows(Throwable.class, () -> underTest.write(input, channel, 0, 1_000));
            assertThat(thrown, sameInstance(failure));
        }
    }

    @Test
    void write_ShouldContinueFromTheRightOffset_WhenTheChannelWritesPartially() throws Exception {
        byte[] content = "0123456789".getBytes();
        ByteArrayOutputStream written = new ByteArrayOutputStream();
        List<Long> offsets = new ArrayList<>();
        FileChannel channel = mock(FileChannel.class);
        when(channel.write(any(ByteBuffer.class), anyLong())).thenAnswer(invocation -> {
            ByteBuffer buffer = invocation.getArgument(0);
            offsets.add(invocation.getArgument(1));
            byte[] piece = new byte[Math.min(3, buffer.remaining())];
            buffer.get(piece);
            written.writeBytes(piece);
            return piece.length;
        });

        underTest.write(new ByteArrayInputStream(content), channel, 100, content.length);

        assertThat(written.toByteArray(), is(content));
        assertThat(offsets, contains(100L, 103L, 106L, 109L));
    }

    @Test
    void write_ShouldThrow_WhenTheChannelMakesNoProgress() throws Exception {
        FileChannel channel = mock(FileChannel.class);
        AtomicInteger calls = new AtomicInteger();
        when(channel.write(any(ByteBuffer.class), anyLong())).thenAnswer(invocation -> {
            if (calls.incrementAndGet() == 1) {
                ByteBuffer buffer = invocation.getArgument(0);
                buffer.position(buffer.position() + 4);
                return 4;
            }
            return 0;
        });

        EOFException thrown = assertThrowsExactly(EOFException.class, () -> underTest.write(new ByteArrayInputStream(new byte[10]), channel, 0, 10));
        assertThat(thrown.getMessage(), is("Premature EOF: Failed to transfer entire file content. Expected 10 bytes, but was missing 6 bytes"));
        assertThat(calls.get(), is(2));
    }

    @Test
    void write_ShouldPropagateTheWriteFailure_AndNotTryAgain() throws Exception {
        IOException failure = new IOException("disk full");
        FileChannel channel = mock(FileChannel.class);
        when(channel.write(any(ByteBuffer.class), anyLong())).thenThrow(failure);

        Throwable thrown = assertThrows(Throwable.class, () -> underTest.write(new ByteArrayInputStream(new byte[10]), channel, 0, 10));
        assertThat(thrown, sameInstance(failure));
        verify(channel).write(any(ByteBuffer.class), anyLong());
    }

    @Test
    void write_ShouldNeverCloseTheInputOrTheChannel() throws Exception {
        TrackingInputStream successful = new TrackingInputStream(new byte[10]);
        TrackingInputStream tooShort = new TrackingInputStream(new byte[5]);

        try (FileChannel channel = FileChannel.open(tempDir.resolve("target"), StandardOpenOption.WRITE, StandardOpenOption.CREATE)) {
            underTest.write(successful, channel, 0, 10);
            assertThrows(EOFException.class, () -> underTest.write(tooShort, channel, 0, 10));

            assertThat(channel.isOpen(), is(true));
        }

        assertThat(successful.closed, is(false));
        assertThat(tooShort.closed, is(false));
    }

    @Test
    void write_ShouldThrowAndWriteNothing_WhenTheThreadIsAlreadyInterrupted() throws Exception {
        Path target = tempDir.resolve("target");

        try (FileChannel channel = FileChannel.open(target, StandardOpenOption.WRITE, StandardOpenOption.CREATE)) {
            Thread.currentThread().interrupt();

            assertThrows(ClosedByInterruptException.class, () -> underTest.write(new ByteArrayInputStream(new byte[10]), channel, 0, 10));

            assertThat(Thread.currentThread().isInterrupted(), is(true));
        }

        assertThat(Files.size(target), is(0L));
    }

    @Test
    void write_ShouldStop_WhenInterruptedBetweenChunks() throws Exception {
        FileChannel channel = mock(FileChannel.class);
        when(channel.write(any(ByteBuffer.class), anyLong())).thenAnswer(invocation -> {
            ByteBuffer buffer = invocation.getArgument(0);
            int length = buffer.remaining();
            buffer.position(buffer.limit());
            Thread.currentThread().interrupt();
            return length;
        });

        assertThrows(ClosedByInterruptException.class, () -> underTest.write(new ByteArrayInputStream(new byte[3 * FileHelper.DEFAULT_BUFFER_SIZE]), channel, 0, 3 * FileHelper.DEFAULT_BUFFER_SIZE));

        verify(channel).write(any(ByteBuffer.class), anyLong());
        assertThat(Thread.currentThread().isInterrupted(), is(true));
    }

    @Test
    void write_ShouldThrow_AfterReadingOneBuffer_WhenTheChannelIsClosed() throws Exception {
        FileChannel channel = FileChannel.open(tempDir.resolve("target"), StandardOpenOption.WRITE, StandardOpenOption.CREATE);
        channel.close();
        ByteArrayInputStream input = new ByteArrayInputStream(new byte[10]);

        assertThrowsExactly(ClosedChannelException.class, () -> underTest.write(input, channel, 0, 5));

        // no more than the requested size is taken from the input
        assertThat(input.available(), is(5));
    }

    @Test
    void write_ShouldThrow_AfterReadingOneBuffer_WhenTheChannelIsReadOnly() throws Exception {
        Path target = Files.writeString(tempDir.resolve("target"), "0123456789");
        ByteArrayInputStream input = new ByteArrayInputStream(new byte[10]);

        try (FileChannel channel = FileChannel.open(target, StandardOpenOption.READ)) {
            assertThrows(NonWritableChannelException.class, () -> underTest.write(input, channel, 0, 5));
        }

        assertThat(input.available(), is(5));
        assertThat(Files.readString(target), is("0123456789"));
    }

    @Test
    void write_ShouldPropagateAWriteFailure_AfterPartialProgress() throws Exception {
        IOException failure = new IOException("disk full");
        FileChannel channel = mock(FileChannel.class);
        when(channel.write(any(ByteBuffer.class), anyLong()))
                .thenAnswer(invocation -> {
                    ByteBuffer buffer = invocation.getArgument(0);
                    buffer.position(buffer.position() + 4);
                    return 4;
                })
                .thenThrow(failure)
                .thenAnswer(invocation -> {
                    ByteBuffer buffer = invocation.getArgument(0);
                    int length = buffer.remaining();
                    buffer.position(buffer.limit());
                    return length;
                });

        Throwable thrown = assertThrows(Throwable.class, () -> underTest.write(new ByteArrayInputStream(new byte[10]), channel, 0, 10));
        assertThat(thrown, sameInstance(failure));
        verify(channel, times(2)).write(any(ByteBuffer.class), anyLong());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void write_ShouldPropagateAReadFailure_BeforeTheFirstByte(boolean checked) throws Exception {
        Exception failure = checked ? new IOException("connection reset") : new IllegalStateException("broken source");
        InputStream input = new InputStream() {
            @Override
            public int read() {
                throw new UnsupportedOperationException();
            }

            @Override
            public int read(byte[] b, int off, int len) throws IOException {
                if (failure instanceof IOException ioException) {
                    throw ioException;
                }
                throw (RuntimeException) failure;
            }
        };
        Path target = tempDir.resolve("target");

        try (FileChannel channel = FileChannel.open(target, StandardOpenOption.WRITE, StandardOpenOption.CREATE)) {
            Throwable thrown = assertThrows(Throwable.class, () -> underTest.write(input, channel, 0, 10));
            assertThat(thrown, sameInstance(failure));
        }

        assertThat(Files.size(target), is(0L));
    }

    @Test
    void write_ShouldExtendTheFile_WhenThePositionIsPastItsEnd() throws Exception {
        Path target = tempDir.resolve("target");

        try (FileChannel channel = FileChannel.open(target, StandardOpenOption.WRITE, StandardOpenOption.CREATE)) {
            underTest.write(new ByteArrayInputStream("abc".getBytes()), channel, 100, 3);
        }

        byte[] expected = new byte[103];
        System.arraycopy("abc".getBytes(), 0, expected, 100, 3);
        assertThat(Files.readAllBytes(target), is(expected));
    }

    @Test
    void write_ShouldKeepChunksApart_WhenWrittenConcurrentlyIntoOneChannel() throws Exception {
        int writers = 8;
        int chunk = FileHelper.DEFAULT_BUFFER_SIZE + 1;
        byte[] expected = new byte[writers * chunk];
        new Random(writers).nextBytes(expected);
        byte[] target = new byte[expected.length];

        CyclicBarrier allHaveRead = new CyclicBarrier(writers);
        CyclicBarrier allAreWriting = new CyclicBarrier(writers);
        Set<Thread> seenByTheChannel = ConcurrentHashMap.newKeySet();
        FileChannel channel = mock(FileChannel.class);
        when(channel.write(any(ByteBuffer.class), anyLong())).thenAnswer(invocation -> {
            ByteBuffer buffer = invocation.getArgument(0);
            long position = invocation.getArgument(1);
            if (seenByTheChannel.add(Thread.currentThread())) {
                // nobody consumes its buffer before every writer holds data
                allAreWriting.await(10, TimeUnit.SECONDS);
            }
            int length = buffer.remaining();
            buffer.get(target, (int) position, length);
            return length;
        });

        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < writers; i++) {
                int position = i * chunk;
                InputStream input = new ByteArrayInputStream(expected, position, chunk) {
                    private boolean waited;

                    @Override
                    public int read(byte[] b, int off, int len) {
                        int read = super.read(b, off, len);
                        if (!waited) {
                            waited = true;
                            assertDoesNotThrow(() -> allHaveRead.await(10, TimeUnit.SECONDS));
                        }
                        return read;
                    }
                };
                futures.add(executor.submit(() -> {
                    underTest.write(input, channel, position, chunk);
                    return null;
                }));
            }
            for (Future<?> future : futures) {
                future.get(30, TimeUnit.SECONDS);
            }
        }

        assertThat(target, is(expected));
    }

    @ParameterizedTest
    @ValueSource(longs = {-1, Long.MIN_VALUE})
    void write_ShouldThrow_BeforeReading_WhenThePositionIsNegative(long position) {
        InputStream input = mock(InputStream.class);
        FileChannel channel = mock(FileChannel.class);

        IllegalArgumentException thrown = assertThrowsExactly(IllegalArgumentException.class, () -> underTest.write(input, channel, position, 5));
        assertThat(thrown.getMessage(), is("Position cannot be negative, got: %d".formatted(position)));
        verifyNoInteractions(input, channel);
    }

    @Test
    void write_ShouldThrow_WhenInterruptedDuringTheLastRead() throws Exception {
        Path target = tempDir.resolve("target");
        InputStream input = new ByteArrayInputStream(new byte[10]) {
            @Override
            public synchronized int read(byte[] b, int off, int len) {
                int read = super.read(b, off, len);
                Thread.currentThread().interrupt();
                return read;
            }
        };

        try (FileChannel channel = FileChannel.open(target, StandardOpenOption.WRITE, StandardOpenOption.CREATE)) {
            assertThrows(ClosedByInterruptException.class, () -> underTest.write(input, channel, 0, 10));
            assertThat(Thread.currentThread().isInterrupted(), is(true));
        }

        assertThat(Files.size(target), is(0L));
    }

    @Test
    void write_ShouldUseTheFullPositionAboveTheIntRange() throws Exception {
        FileChannel channel = mock(FileChannel.class);
        when(channel.write(any(ByteBuffer.class), anyLong())).thenAnswer(invocation -> {
            ByteBuffer buffer = invocation.getArgument(0);
            int length = buffer.remaining();
            buffer.position(buffer.limit());
            return length;
        });

        underTest.write(new ByteArrayInputStream(new byte[10]), channel, 1L << 33, 10);

        verify(channel).write(any(ByteBuffer.class), eq(1L << 33));
    }

    @Test
    void write_ShouldRejectNullArguments_BeforeAnythingElse() {
        ByteArrayInputStream input = new ByteArrayInputStream(new byte[10]);
        FileChannel channel = mock(FileChannel.class);

        // the position and the size are invalid too
        NullPointerException thrown = assertThrowsExactly(NullPointerException.class, () -> underTest.write(null, channel, -1, 0));
        assertThat(thrown.getMessage(), is("sourceInputStream"));
        NullPointerException thrown2 = assertThrowsExactly(NullPointerException.class, () -> underTest.write(input, null, -1, 0));
        assertThat(thrown2.getMessage(), is("fileChannelWriteTo"));

        assertThat(input.available(), is(10));
        verifyNoInteractions(channel);
    }

    @ParameterizedTest
    @ValueSource(longs = {1L << 31, 1L << 32, Long.MAX_VALUE})
    void write_ShouldReportAnEarlyEnd_WhenTheSizeIsAboveTheIntRange(long size) throws Exception {
        byte[] content = randomBytes(10);
        Path target = tempDir.resolve("target");

        try (FileChannel channel = FileChannel.open(target, StandardOpenOption.WRITE, StandardOpenOption.CREATE)) {
            EOFException thrown = assertThrowsExactly(EOFException.class, () -> underTest.write(new ByteArrayInputStream(content), channel, 0, size));
            assertThat(thrown.getMessage(), is("Premature EOF: Failed to transfer entire file content. Expected %d bytes, but was missing %d bytes".formatted(size, size - 10)));
        }

        assertThat(Files.readAllBytes(target), is(content));
    }

    @Test
    void write_ShouldNeitherForceNorCloseTheChannel() throws Exception {
        FileChannel channel = mock(FileChannel.class);
        when(channel.write(any(ByteBuffer.class), anyLong())).thenAnswer(invocation -> {
            ByteBuffer buffer = invocation.getArgument(0);
            int length = buffer.remaining();
            buffer.position(buffer.limit());
            return length;
        });

        underTest.write(new ByteArrayInputStream(new byte[10]), channel, 0, 10);

        verify(channel, never()).force(anyBoolean());
        verify(channel, never()).close();
    }

    @Test
    void write_ShouldNotBreakABlockedRead_AndThrowAfterIt_WhenInterrupted() throws Exception {
        Path target = tempDir.resolve("target");
        CountDownLatch reading = new CountDownLatch(1);
        AtomicBoolean released = new AtomicBoolean();
        InputStream input = new ByteArrayInputStream(new byte[10]) {
            @Override
            public int read(byte[] b, int off, int len) {
                reading.countDown();
                // waits without noticing the interrupt, as a blocked socket read does
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
                while (!released.get() && System.nanoTime() < deadline) {
                    Thread.onSpinWait();
                }
                return super.read(b, off, len);
            }
        };
        AtomicReference<Throwable> thrown = new AtomicReference<>();
        AtomicBoolean flagKept = new AtomicBoolean();

        try (FileChannel channel = FileChannel.open(target, StandardOpenOption.WRITE, StandardOpenOption.CREATE)) {
            Thread writer = Thread.ofPlatform().start(() -> {
                thrown.set(assertThrows(Throwable.class, () -> underTest.write(input, channel, 0, 10)));
                flagKept.set(Thread.currentThread().isInterrupted());
            });
            assertThat(reading.await(10, TimeUnit.SECONDS), is(true));
            writer.interrupt();

            assertThat(writer.join(Duration.ofMillis(200)), is(false));
            released.set(true);
            assertThat(writer.join(Duration.ofSeconds(10)), is(true));
        }

        assertThat(thrown.get(), instanceOf(ClosedByInterruptException.class));
        assertThat(flagKept.get(), is(true));
        assertThat(Files.size(target), is(0L));
    }

    // readStream

    @Test
    void readStream_ShouldReturnLimitedBytes_WhenUsingReadAllBytes() throws Exception {
        try (InputStream inputStream = underTest.readStream(numbers, 0, 2)) {
            assertThat(new String(inputStream.readAllBytes()), is("12"));
        }
    }

    @Test
    void readStream_ShouldReturnLimitedBytes_WhenReadInChunksFromStart() throws Exception {
        try (InputStream inputStream = underTest.readStream(numbers, 0, 4)) {
            assertThat(readInChunksOfThree(inputStream), is("1234"));
        }
    }

    @Test
    void readStream_ShouldStartFromOffset_WhenReadInChunks() throws Exception {
        try (InputStream inputStream = underTest.readStream(numbers, 2, 4)) {
            assertThat(readInChunksOfThree(inputStream), is("3456"));
        }
    }

    @ParameterizedTest
    @CsvSource({"0, 10, 1234567890", "7, 3, 890"})
    void readStream_ShouldReturnTheRange_WhenItEndsAtTheEndOfTheFile(long skip, int take, String expected)
            throws Exception {
        try (InputStream inputStream = underTest.readStream(numbers, skip, take)) {
            assertThat(new String(inputStream.readAllBytes()), is(expected));
        }
    }

    @ParameterizedTest
    @CsvSource({"0, 11", "7, 4", "9, 2", "0, 2147483647", "9, 2147483647"})
    void readStream_ShouldThrow_BeforeOpeningTheFile_WhenTheRangeIsPastTheEnd(long skip, int take) {
        try (MockedStatic<FileChannel> fileChannels = mockStatic(FileChannel.class)) {
            IllegalArgumentException thrown = assertThrowsExactly(IllegalArgumentException.class, () -> underTest.readStream(numbers, skip, take));
            assertThat(thrown.getMessage(), is("Range is outside the file: skip %d, take %d, file size 10".formatted(skip, take)));
            fileChannels.verifyNoInteractions();
        }
    }

    @ParameterizedTest
    @CsvSource({"5, 345", "2, ''", "0, ''"})
    void readStream_ShouldEndEarly_WhenTheFileIsCutAfterOpening(long sizeAfterCut, String expected) throws Exception {
        Path source = Files.writeString(tempDir.resolve("source"), "1234567890");

        try (InputStream inputStream = underTest.readStream(source, 2, 8)) {
            try (FileChannel channel = FileChannel.open(source, StandardOpenOption.WRITE)) {
                channel.truncate(sizeAfterCut);
            }

            assertThat(new String(inputStream.readAllBytes()), is(expected));
        }
    }

    @Test
    void readStream_ShouldReturnTheLastByte_WhenSkipIsOneLessThanTheFileSize() throws Exception {
        try (InputStream inputStream = underTest.readStream(numbers, 9, 1)) {
            assertThat(new String(inputStream.readAllBytes()), is("0"));
        }
    }

    @ParameterizedTest
    @ValueSource(longs = {-1, 10, 11})
    void readStream_ShouldThrow_WhenSkipIsOutsideTheFile(long skip) {
        IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class, () -> underTest.readStream(numbers, skip, 4));
        assertThat(thrown.getMessage(), is("Invalid skip position: %d. File size: 10".formatted(skip)));
    }

    @Test
    void readStream_ShouldThrow_WhenTheFileIsEmpty() throws Exception {
        Path empty = Files.writeString(tempDir.resolve("empty"), "");

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class, () -> underTest.readStream(empty, 0, 1));
        assertThat(thrown.getMessage(), is("Invalid skip position: 0. File size: 0"));
    }

    @Test
    void readStream_ShouldThrow_WhenTheFileDoesNotExist() {
        assertThrows(NoSuchFileException.class, () -> underTest.readStream(tempDir.resolve("missing"), 0, 1));
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1, Integer.MIN_VALUE})
    void readStream_ShouldThrow_BeforeLookingAtTheFile_WhenTakeIsNotPositive(int take) {
        Path missing = tempDir.resolve("missing");

        try (MockedStatic<FileChannel> fileChannels = mockStatic(FileChannel.class)) {
            IllegalArgumentException thrown = assertThrowsExactly(IllegalArgumentException.class, () -> underTest.readStream(missing, -1, take));
            assertThat(thrown.getMessage(), is("Take must be strictly positive, got: %d".formatted(take)));
            fileChannels.verifyNoInteractions();
        }
    }

    @Test
    void readStream_ShouldCloseTheChannelAndRethrow_WhenPositioningFails() throws Exception {
        IOException failure = new IOException("cannot seek");
        FileChannel channel = mock(FileChannel.class);
        when(channel.position(3)).thenThrow(failure);

        try (MockedStatic<FileChannel> fileChannels = mockStatic(FileChannel.class)) {
            fileChannels.when(() -> FileChannel.open(numbers, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS))
                    .thenReturn(channel);

            Throwable thrown = assertThrows(Throwable.class, () -> underTest.readStream(numbers, 3, 1));
            assertThat(thrown, sameInstance(failure));
        }
        verify(channel).close();
    }

    @Test
    void readStream_ShouldKeepTheCloseFailureAsSuppressed_WhenPositioningAndClosingFail() throws Exception {
        IOException failure = new IOException("cannot seek");
        IOException closeFailure = new IOException("close failed");
        FileChannel channel = mock(FileChannel.class);
        when(channel.position(3)).thenThrow(failure);
        doThrow(closeFailure).when(channel).close();

        try (MockedStatic<FileChannel> fileChannels = mockStatic(FileChannel.class)) {
            fileChannels.when(() -> FileChannel.open(numbers, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS))
                    .thenReturn(channel);

            Throwable thrown = assertThrows(Throwable.class, () -> underTest.readStream(numbers, 3, 1));
            assertThat(thrown, sameInstance(failure));
            assertThat(thrown.getSuppressed(), hasItemInArray(closeFailure));
        }
    }

    @Test
    void readStream_ShouldRethrow_WhenTheFileCannotBeOpened() {
        IOException failure = new IOException("access denied");

        try (MockedStatic<FileChannel> fileChannels = mockStatic(FileChannel.class)) {
            fileChannels.when(() -> FileChannel.open(numbers, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS))
                    .thenThrow(failure);

            Throwable thrown = assertThrows(Throwable.class, () -> underTest.readStream(numbers, 0, 1));
            assertThat(thrown, sameInstance(failure));
            assertThat(thrown.getSuppressed(), emptyArray());
        }
    }

    @Test
    void readStream_ShouldThrow_WhenTheThreadIsAlreadyInterrupted() {
        Thread.currentThread().interrupt();

        assertThrows(ClosedByInterruptException.class, () -> underTest.readStream(numbers, 1, 1));
        assertThat(Thread.currentThread().isInterrupted(), is(true));
    }

    @Test
    void readStream_ShouldReturnAnInterruptibleStream() throws Exception {
        try (InputStream inputStream = underTest.readStream(numbers, 0, 4)) {
            assertThat(inputStream.read(), is((int) '1'));
            Thread.currentThread().interrupt();

            assertThrows(ClosedByInterruptException.class, inputStream::read);
        }
    }

    @Test
    void readStream_ShouldRejectANullPath_BeforeAnythingElse() {
        NullPointerException thrown = assertThrowsExactly(NullPointerException.class, () -> underTest.readStream(null, -1, 0));
        assertThat(thrown.getMessage(), is("path"));
    }

    @Test
    void readStream_ShouldCloseTheChannel_WhenTheCallerClosesTheStream() throws Exception {
        FileChannel channel = mock(FileChannel.class);

        try (MockedStatic<FileChannel> fileChannels = mockStatic(FileChannel.class)) {
            fileChannels.when(() -> FileChannel.open(numbers, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS))
                    .thenReturn(channel);

            InputStream stream = underTest.readStream(numbers, 0, 4);
            verify(channel, never()).close();
            stream.close();
        }
        verify(channel).close();
    }

    @Test
    void readStream_ShouldRefuseASymbolicLink() throws Exception {
        Path link = symbolicLinkTo(Files.writeString(tempDir.resolve("source"), "content"));

        assertThrows(IOException.class, () -> underTest.readStream(link, 0, 4));
    }

    /**
     * The size is above 4 GiB, so that an int made from {@code skip} or from {@code size - skip} is wrong.
     * The file is sparse: only its two ends take space.
     */
    @ParameterizedTest
    @CsvSource({"4294967302, 4, tail", "0, 20, head-of-a-large-file"})
    void readStream_ShouldReadTheRange_WhenTheFileIsLargerThanTheIntRange(long skip, int take, String expected)
            throws Exception {
        long size = (1L << 32) + 10;
        Path source = tempDir.resolve("sparse");
        try (FileChannel channel = FileChannel.open(source,
                StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE, StandardOpenOption.SPARSE)) {
            channel.write(ByteBuffer.wrap("head-of-a-large-file".getBytes()), 0);
            channel.write(ByteBuffer.wrap("tail".getBytes()), size - 4);
        }

        try (InputStream inputStream = underTest.readStream(source, skip, take)) {
            assertThat(new String(inputStream.readAllBytes()), is(expected));
        }
        IllegalArgumentException thrown = assertThrowsExactly(IllegalArgumentException.class, () -> underTest.readStream(source, size - 4, 5));
        assertThat(thrown.getMessage(), is("Range is outside the file: skip %d, take 5, file size %d".formatted(size - 4, size)));
    }

    // outputStreamConsumer

    @Test
    void outputStreamConsumer_ShouldReplaceTheWholeContent() throws Exception {
        Path target = Files.writeString(tempDir.resolve("target"), "a much longer previous content");

        underTest.outputStreamConsumer(target, out -> out.write("new".getBytes()));

        assertThat(Files.readString(target), is("new"));
    }

    @Test
    void outputStreamConsumer_ShouldThrowAndNotCallTheConsumer_WhenTheFileDoesNotExist() {
        AtomicInteger calls = new AtomicInteger();
        Path missing = tempDir.resolve("missing");

        assertThrows(NoSuchFileException.class, () -> underTest.outputStreamConsumer(missing, out -> calls.incrementAndGet()));
        assertThat(calls.get(), is(0));
        assertThat(Files.exists(missing), is(false));
    }

    @Test
    void outputStreamConsumer_ShouldStayUsable_WhenTheConsumerClosesTheStream() throws Exception {
        Path target = Files.writeString(tempDir.resolve("target"), "");

        underTest.outputStreamConsumer(target, out -> {
            try (out) {
                out.write('a');
            }
            out.write('b');
        });

        assertThat(Files.readString(target), is("ab"));
    }

    @Test
    void outputStreamConsumer_ShouldPropagateTheConsumerFailure_AndNotForce() throws Exception {
        Path target = tempDir.resolve("target");
        IOException failure = new IOException("serialization failed");
        FileChannel channel = mock(FileChannel.class);

        try (MockedStatic<FileChannel> fileChannels = mockStatic(FileChannel.class)) {
            fileChannels.when(() -> FileChannel.open(target, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING))
                    .thenReturn(channel);

            Throwable thrown = assertThrows(Throwable.class, () -> underTest.outputStreamConsumer(target, out -> {
                throw failure;
            }));
            assertThat(thrown, sameInstance(failure));
        }
        verify(channel, never()).force(true);
        // closed by the output stream and again by the try-with-resources block
        verify(channel, atLeastOnce()).close();
    }

    @Test
    void outputStreamConsumer_ShouldPropagateARuntimeExceptionOfTheConsumer() throws Exception {
        Path target = Files.writeString(tempDir.resolve("target"), "");
        UncheckedIOException failure = new UncheckedIOException(new IOException("broken"));

        Throwable thrown = assertThrows(Throwable.class, () -> underTest.outputStreamConsumer(target, out -> {
            throw failure;
        }));
        assertThat(thrown, sameInstance(failure));
    }

    @Test
    void outputStreamConsumer_ShouldForceTheDataToDisk_AfterTheConsumerAndBeforeClosing() throws Exception {
        Path target = tempDir.resolve("target");
        FileChannel channel = mock(FileChannel.class);
        when(channel.write(any(ByteBuffer.class))).thenAnswer(invocation -> {
            ByteBuffer buffer = invocation.getArgument(0);
            int length = buffer.remaining();
            buffer.position(buffer.limit());
            return length;
        });

        try (MockedStatic<FileChannel> fileChannels = mockStatic(FileChannel.class)) {
            fileChannels.when(() -> FileChannel.open(target, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING))
                    .thenReturn(channel);

            underTest.outputStreamConsumer(target, out -> out.write(1));
        }

        InOrder inOrder = inOrder(channel);
        inOrder.verify(channel).write(any(ByteBuffer.class));
        inOrder.verify(channel).force(true);
        inOrder.verify(channel, atLeastOnce()).close();
    }

    @Test
    void outputStreamConsumer_ShouldThrow_WhenInterruptedBeforeAWrite() throws Exception {
        Path target = Files.writeString(tempDir.resolve("target"), "");

        assertThrows(ClosedByInterruptException.class, () -> underTest.outputStreamConsumer(target, out -> {
            Thread.currentThread().interrupt();
            out.write(1);
        }));

        assertThat(Files.size(target), is(0L));
        assertThat(Thread.currentThread().isInterrupted(), is(true));
    }

    @Test
    void outputStreamConsumer_ShouldThrow_WhenInterruptedAfterTheLastWrite() throws Exception {
        Path target = Files.writeString(tempDir.resolve("target"), "");

        assertThrows(ClosedByInterruptException.class, () -> underTest.outputStreamConsumer(target, out -> {
            out.write(1);
            Thread.currentThread().interrupt();
        }));
    }

    @Test
    void outputStreamConsumer_ShouldPropagateTheForceFailure_AndCloseTheChannel() throws Exception {
        Path target = tempDir.resolve("target");
        IOException failure = new IOException("force failed");
        FileChannel channel = mock(FileChannel.class);
        doThrow(failure).when(channel).force(true);

        try (MockedStatic<FileChannel> fileChannels = mockStatic(FileChannel.class)) {
            fileChannels.when(() -> FileChannel.open(target, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING))
                    .thenReturn(channel);

            Throwable thrown = assertThrows(Throwable.class, () -> underTest.outputStreamConsumer(target, out -> {
            }));
            assertThat(thrown, sameInstance(failure));
        }
        verify(channel, atLeastOnce()).close();
    }

    @Test
    void outputStreamConsumer_ShouldLeaveTheFileUntouched_WhenAnArgumentIsNull() throws Exception {
        Path target = Files.writeString(tempDir.resolve("target"), "previous content");
        AtomicInteger calls = new AtomicInteger();

        NullPointerException thrown = assertThrowsExactly(NullPointerException.class, () -> underTest.outputStreamConsumer(null, out -> calls.incrementAndGet()));
        assertThat(thrown.getMessage(), is("path"));
        NullPointerException thrown2 = assertThrowsExactly(NullPointerException.class, () -> underTest.outputStreamConsumer(target, null));
        assertThat(thrown2.getMessage(), is("outputStreamConsumer"));

        assertThat(calls.get(), is(0));
        assertThat(Files.readString(target), is("previous content"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "ab"})
    void outputStreamConsumer_ShouldLeaveWhatWasWritten_WhenTheConsumerFails(String written) throws Exception {
        Path target = Files.writeString(tempDir.resolve("target"), "previous content");
        IOException failure = new IOException("serialization failed");

        Throwable thrown = assertThrows(Throwable.class, () -> underTest.outputStreamConsumer(target, out -> {
            out.write(written.getBytes());
            throw failure;
        }));
        assertThat(thrown, sameInstance(failure));

        assertThat(Files.readString(target), is(written));
    }

    @Test
    void outputStreamConsumer_ShouldThrow_WhenInterruptedWithoutAnyWrite() throws Exception {
        Path target = Files.writeString(tempDir.resolve("target"), "previous content");

        assertThrows(ClosedByInterruptException.class, () -> underTest.outputStreamConsumer(target, out -> Thread.currentThread().interrupt()));

        assertThat(Thread.currentThread().isInterrupted(), is(true));
    }

    // sha256

    @Test
    void sha256_ShouldBeIdempotent_WhenCalledMultipleTimes() throws Exception {
        String expected = "c775e7b757ede630cd0aa1113bd102661ab38829ca52a6422ab782862f268646";

        assertThat(underTest.sha256(numbers), is(expected));
        assertThat(underTest.sha256(numbers), is(expected));
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1, FileHelper.DEFAULT_BUFFER_SIZE - 1, FileHelper.DEFAULT_BUFFER_SIZE, FileHelper.DEFAULT_BUFFER_SIZE + 1, 3 * FileHelper.DEFAULT_BUFFER_SIZE, 1_000_003})
    void sha256_ShouldMatchTheDigestOfTheContent(int size) throws Exception {
        byte[] content = randomBytes(size);
        Path file = Files.write(tempDir.resolve("file"), content);

        assertThat(underTest.sha256(file), is(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content))));
    }

    @Test
    void sha256_ShouldThrow_WhenTheFileDoesNotExist() {
        assertThrows(NoSuchFileException.class, () -> underTest.sha256(tempDir.resolve("missing")));
    }

    @Test
    void sha256_ShouldThrow_WhenTheFileShrinksWhileBeingHashed() throws Exception {
        Path file = tempDir.resolve("file");
        FileChannel channel = mock(FileChannel.class);
        // truncated to exactly what has been read, so only the size at the start tells
        when(channel.size()).thenReturn(100L, 40L);
        when(channel.read(any(ByteBuffer.class))).thenAnswer(invocation -> {
            invocation.<ByteBuffer>getArgument(0).put(new byte[40]);
            return 40;
        }).thenReturn(-1);

        try (MockedStatic<FileChannel> fileChannels = mockStatic(FileChannel.class)) {
            fileChannels.when(() -> FileChannel.open(file, StandardOpenOption.READ)).thenReturn(channel);

            IOException thrown = assertThrowsExactly(IOException.class, () -> underTest.sha256(file));
            assertThat(thrown.getMessage(), is("Concurrent modification detected: size at start 100, size now 40, hashed 40 bytes of %s".formatted(file)));
        }
    }

    @Test
    void sha256_ShouldThrow_WhenTheFileGrowsInTheMiddleOfAChunk() throws Exception {
        Path file = tempDir.resolve("file");
        FileChannel channel = mock(FileChannel.class);
        when(channel.size()).thenReturn(10L, 20L);
        // a short read, then as much of the grown file as the buffer has room for
        when(channel.read(any(ByteBuffer.class))).thenAnswer(invocation -> {
            invocation.<ByteBuffer>getArgument(0).put(new byte[3]);
            return 3;
        }).thenAnswer(invocation -> {
            ByteBuffer buffer = invocation.getArgument(0);
            int length = buffer.remaining();
            buffer.put(new byte[length]);
            return length;
        });

        try (MockedStatic<FileChannel> fileChannels = mockStatic(FileChannel.class)) {
            fileChannels.when(() -> FileChannel.open(file, StandardOpenOption.READ)).thenReturn(channel);

            IOException thrown = assertThrowsExactly(IOException.class, () -> underTest.sha256(file));
            assertThat(thrown.getMessage(), is("Concurrent modification detected: size at start 10, size now 20, hashed 10 bytes of %s".formatted(file)));
        }
    }

    @Test
    void sha256_ShouldPropagateTheReadFailure() throws Exception {
        Path file = tempDir.resolve("file");
        IOException failure = new IOException("bad sector");
        FileChannel channel = mock(FileChannel.class);
        when(channel.size()).thenReturn(10L);
        when(channel.read(any(ByteBuffer.class))).thenThrow(failure);

        try (MockedStatic<FileChannel> fileChannels = mockStatic(FileChannel.class)) {
            fileChannels.when(() -> FileChannel.open(file, StandardOpenOption.READ)).thenReturn(channel);

            Throwable thrown = assertThrows(Throwable.class, () -> underTest.sha256(file));
            assertThat(thrown, sameInstance(failure));
        }
    }

    @Test
    void sha256_ShouldThrow_WhenTheThreadIsAlreadyInterrupted() {
        Thread.currentThread().interrupt();

        assertThrows(ClosedByInterruptException.class, () -> underTest.sha256(numbers));
        assertThat(Thread.currentThread().isInterrupted(), is(true));
    }

    @Test
    void sha256_ShouldThrow_WhenTheInterruptArrivesBetweenReadAndHashing() throws Exception {
        Path file = tempDir.resolve("file");
        FileChannel channel = mock(FileChannel.class);
        when(channel.size()).thenReturn(10L);
        when(channel.read(any(ByteBuffer.class))).thenAnswer(invocation -> {
            invocation.<ByteBuffer>getArgument(0).put(new byte[10]);
            Thread.currentThread().interrupt();
            return 10;
        });

        try (MockedStatic<FileChannel> fileChannels = mockStatic(FileChannel.class)) {
            fileChannels.when(() -> FileChannel.open(file, StandardOpenOption.READ)).thenReturn(channel);

            IOException thrown = assertThrows(IOException.class, () -> underTest.sha256(file));
            assertThat(thrown.getCause(), instanceOf(InterruptedException.class));
        }
    }

    @Test
    @Timeout(value = 10, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void sha256_ShouldThrow_WhenAReadReturnsNothing() throws Exception {
        Path file = tempDir.resolve("file");
        FileChannel channel = mock(FileChannel.class);
        when(channel.size()).thenReturn(8L);
        when(channel.read(any(ByteBuffer.class))).thenReturn(0)
                .thenThrow(new AssertionError("read again after a read that returned nothing"));

        try (MockedStatic<FileChannel> fileChannels = mockStatic(FileChannel.class)) {
            fileChannels.when(() -> FileChannel.open(file, StandardOpenOption.READ)).thenReturn(channel);

            IOException thrown = assertThrowsExactly(IOException.class, () -> underTest.sha256(file));
            assertThat(thrown.getMessage(), is("Concurrent modification detected: size at start 8, size now 8, hashed 0 bytes of %s".formatted(file)));
        }
        verify(channel).read(any(ByteBuffer.class));
    }

    @Test
    void sha256_ShouldKeepReading_AfterAShortRead() throws Exception {
        Path file = tempDir.resolve("file");
        FileChannel channel = channelWithAShortRead();

        try (MockedStatic<FileChannel> fileChannels = mockStatic(FileChannel.class)) {
            fileChannels.when(() -> FileChannel.open(file, StandardOpenOption.READ)).thenReturn(channel);

            // SHA-256 of "abcdefgh"
            assertThat(underTest.sha256(file), is("9c56cc51b374c3ba189210d5b6d4bf57790d351c96c47c02190ecf1e430635ab"));
        }
    }

    @Test
    void sha256_ShouldThrow_WhenTheFileGrowsOnAChunkBoundary() throws Exception {
        Path file = tempDir.resolve("file");
        FileChannel channel = mock(FileChannel.class);
        when(channel.size()).thenReturn(3L, 6L);
        when(channel.read(any(ByteBuffer.class))).thenAnswer(invocation -> {
            invocation.<ByteBuffer>getArgument(0).put("abc".getBytes());
            return 3;
        });

        try (MockedStatic<FileChannel> fileChannels = mockStatic(FileChannel.class)) {
            fileChannels.when(() -> FileChannel.open(file, StandardOpenOption.READ)).thenReturn(channel);

            IOException thrown = assertThrowsExactly(IOException.class, () -> underTest.sha256(file));
            assertThat(thrown.getMessage(), is("Concurrent modification detected: size at start 3, size now 6, hashed 3 bytes of %s".formatted(file)));
        }
        // nothing past the size it started with is read
        verify(channel).read(any(ByteBuffer.class));
    }

    @Test
    void sha256_ShouldNotRead_WhenTheFileWasEmptyAtTheStart() throws Exception {
        Path file = tempDir.resolve("file");
        FileChannel channel = mock(FileChannel.class);
        when(channel.size()).thenReturn(0L);
        when(channel.read(any(ByteBuffer.class))).thenReturn(3);

        try (MockedStatic<FileChannel> fileChannels = mockStatic(FileChannel.class)) {
            fileChannels.when(() -> FileChannel.open(file, StandardOpenOption.READ)).thenReturn(channel);

            assertThat(underTest.sha256(file), is(digestOf(new byte[0])));
        }
        verify(channel, never()).read(any(ByteBuffer.class));
    }

    @Test
    void sha256_ShouldThrow_WhenInterruptedDuringTheLastChunkOrEarlier() throws Exception {
        Path file = tempDir.resolve("file");
        FileChannel channel = mock(FileChannel.class);
        when(channel.size()).thenReturn(3L);
        when(channel.read(any(ByteBuffer.class))).thenAnswer(invocation -> {
            invocation.<ByteBuffer>getArgument(0).put("abc".getBytes());
            Thread.currentThread().interrupt();
            return 3;
        });

        try (MockedStatic<FileChannel> fileChannels = mockStatic(FileChannel.class)) {
            fileChannels.when(() -> FileChannel.open(file, StandardOpenOption.READ)).thenReturn(channel);

            IOException thrown = assertThrows(IOException.class, () -> underTest.sha256(file));
            assertThat(thrown.getCause(), instanceOf(InterruptedException.class));
        }
        assertThat(Thread.currentThread().isInterrupted(), is(true));
    }

    @Test
    void sha256_ShouldThrow_WhenInterruptedDuringTheLastChunkOrEarlier_OfAnEmptyFile() throws Exception {
        Path file = tempDir.resolve("file");
        FileChannel channel = mock(FileChannel.class);
        when(channel.size()).thenAnswer(invocation -> {
            Thread.currentThread().interrupt();
            return 0L;
        });

        try (MockedStatic<FileChannel> fileChannels = mockStatic(FileChannel.class)) {
            fileChannels.when(() -> FileChannel.open(file, StandardOpenOption.READ)).thenReturn(channel);

            IOException thrown = assertThrows(IOException.class, () -> underTest.sha256(file));
            assertThat(thrown.getCause(), instanceOf(InterruptedException.class));
        }
        assertThat(Thread.currentThread().isInterrupted(), is(true));
    }

    @Test
    void sha256_ShouldPropagateAReadFailure_AfterTheFirstChunk() throws Exception {
        Path file = tempDir.resolve("file");
        IOException failure = new IOException("bad sector");
        FileChannel channel = mock(FileChannel.class);
        when(channel.size()).thenReturn(3L * FileHelper.DEFAULT_BUFFER_SIZE);
        when(channel.read(any(ByteBuffer.class)))
                .thenAnswer(invocation -> fill(invocation.getArgument(0), (byte) 'a'))
                .thenThrow(failure)
                .thenAnswer(invocation -> fill(invocation.getArgument(0), (byte) 'b'));

        try (MockedStatic<FileChannel> fileChannels = mockStatic(FileChannel.class)) {
            fileChannels.when(() -> FileChannel.open(file, StandardOpenOption.READ)).thenReturn(channel);

            Throwable thrown = assertThrows(Throwable.class, () -> underTest.sha256(file));
            assertThat(thrown, sameInstance(failure));
        }
        verify(channel).close();
    }

    @Test
    void sha256_ShouldPropagateTheCloseFailureOfTheFile() throws Exception {
        Path file = tempDir.resolve("file");
        IOException failure = new IOException("close failed");
        FileChannel channel = mock(FileChannel.class);
        doThrow(failure).when(channel).close();

        try (MockedStatic<FileChannel> fileChannels = mockStatic(FileChannel.class)) {
            fileChannels.when(() -> FileChannel.open(file, StandardOpenOption.READ)).thenReturn(channel);

            Throwable thrown = assertThrows(Throwable.class, () -> underTest.sha256(file));
            assertThat(thrown, sameInstance(failure));
        }
    }

    @Test
    void sha256_ShouldHandleASizeAboveTheIntRange() throws Exception {
        Path file = tempDir.resolve("file");
        FileChannel channel = mock(FileChannel.class);
        when(channel.size()).thenReturn(3_000_000_000L);
        when(channel.read(any(ByteBuffer.class))).thenReturn(-1);

        try (MockedStatic<FileChannel> fileChannels = mockStatic(FileChannel.class)) {
            fileChannels.when(() -> FileChannel.open(file, StandardOpenOption.READ)).thenReturn(channel);

            IOException thrown = assertThrowsExactly(IOException.class, () -> underTest.sha256(file));
            assertThat(thrown.getMessage(), containsString("size at start 3000000000"));
        }
    }

    @Test
    void sha256_ShouldRejectANullPath() {
        NullPointerException thrown = assertThrowsExactly(NullPointerException.class, () -> underTest.sha256(null));
        assertThat(thrown.getMessage(), is("path"));
    }

    @Test
    void sha256_ShouldFollowASymbolicLink() throws Exception {
        byte[] content = randomBytes(100);
        Path link = symbolicLinkTo(Files.write(tempDir.resolve("source"), content));

        assertThat(underTest.sha256(link), is(digestOf(content)));
    }

    // helpers

    /**
     * Eight bytes, delivered as three bytes and then the other five.
     */
    private FileChannel channelWithAShortRead() throws IOException {
        FileChannel channel = mock(FileChannel.class);
        when(channel.size()).thenReturn(8L);
        when(channel.read(any(ByteBuffer.class)))
                .thenAnswer(invocation -> {
                    invocation.<ByteBuffer>getArgument(0).put("abc".getBytes());
                    return 3;
                })
                .thenAnswer(invocation -> {
                    invocation.<ByteBuffer>getArgument(0).put("defgh".getBytes());
                    return 5;
                });
        return channel;
    }

    /**
     * A read that uses all the room the buffer has.
     */
    private int fill(ByteBuffer buffer, byte value) {
        int length = buffer.remaining();
        for (int i = 0; i < length; i++) {
            buffer.put(value);
        }
        return length;
    }

    private String digestOf(byte[] content) throws NoSuchAlgorithmException {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
    }

    /**
     * Skips the test where the process may not create symbolic links (Windows without the privilege).
     */
    private Path symbolicLinkTo(Path target) {
        try {
            return Files.createSymbolicLink(tempDir.resolve("link"), target);
        } catch (IOException | UnsupportedOperationException e) {
            return Assumptions.abort("symbolic links cannot be created: " + e.getMessage());
        }
    }

    private byte[] randomBytes(int size) {
        byte[] bytes = new byte[size];
        new Random(size).nextBytes(bytes);
        return bytes;
    }

    private String readInChunksOfThree(InputStream inputStream) throws IOException {
        StringBuilder result = new StringBuilder();
        byte[] bytes = new byte[3];
        int read;
        while ((read = inputStream.read(bytes)) != -1) {
            result.append(new String(bytes, 0, read));
        }
        return result.toString();
    }

    private OutputStream onFirstWrite(Executable action, OutputStream sink) {
        return new OutputStream() {
            private boolean done;

            @Override
            public void write(int b) {
                throw new UnsupportedOperationException();
            }

            @Override
            public void write(byte[] b, int off, int len) throws IOException {
                sink.write(b, off, len);
                if (!done) {
                    done = true;
                    assertDoesNotThrow(action);
                }
            }
        };
    }

    /**
     * Fails on one write call and works again on the next ones.
     */
    private static final class FailingOnceOutputStream extends OutputStream {

        private final ByteArrayOutputStream accepted = new ByteArrayOutputStream();

        private final int failingCall;

        private final IOException failure;

        private int writeCalls;

        private FailingOnceOutputStream(int failingCall, IOException failure) {
            this.failingCall = failingCall;
            this.failure = failure;
        }

        @Override
        public void write(int b) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            writeCalls++;
            if (writeCalls == failingCall) {
                throw failure;
            }
            accepted.write(b, off, len);
        }
    }

    private static class TrackingOutputStream extends ByteArrayOutputStream {

        private boolean closed;

        @Override
        public void close() {
            closed = true;
        }
    }

    private static final class TrackingInputStream extends ByteArrayInputStream {

        private boolean closed;

        private TrackingInputStream(byte[] bytes) {
            super(bytes);
        }

        @Override
        public void close() {
            closed = true;
        }
    }
}
