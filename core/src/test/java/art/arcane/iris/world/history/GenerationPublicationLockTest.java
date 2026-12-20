package art.arcane.iris.world.history;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class GenerationPublicationLockTest {
    private static final String LOCK_FILE = "publication.lock";
    private static final long OTHER_THREAD_WAIT_SECONDS = 5L;

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void refusesALockFileOutsideItsDirectory() throws IOException {
        Path directory = folder.newFolder("history").toPath();
        Files.createDirectories(directory.resolve("nested"));

        assertThrows(IOException.class, () -> GenerationPublicationLock.acquire(directory, "../" + LOCK_FILE));
        assertThrows(IOException.class, () -> GenerationPublicationLock.acquire(directory, "nested/" + LOCK_FILE));
    }

    @Test
    public void refusesASymlinkedDirectory() throws IOException {
        Path target = folder.newFolder("real").toPath();
        Path link = Files.createSymbolicLink(folder.getRoot().toPath().resolve("link"), target);

        assertThrows(IOException.class, () -> GenerationPublicationLock.acquire(link, LOCK_FILE));
    }

    @Test
    public void closingLetsAnotherThreadTakeTheLock() throws Exception {
        Path directory = folder.newFolder("history").toPath();

        GenerationPublicationLock.acquire(directory, LOCK_FILE).close();

        acquireAndCloseOnAnotherThread(directory);
    }

    @Test
    public void failedAcquireReleasesTheProcessLock() throws Exception {
        Path directory = folder.newFolder("history").toPath();
        GenerationPublicationLock held = GenerationPublicationLock.acquire(directory, LOCK_FILE);

        assertThrows(OverlappingFileLockException.class, () -> GenerationPublicationLock.acquire(directory, LOCK_FILE));
        held.close();

        acquireAndCloseOnAnotherThread(directory);
    }

    @Test
    public void failingToLockClosesTheChannelAndReleasesTheProcessLock() throws Exception {
        Path directory = folder.newFolder("history").toPath();
        FileChannel channel = mock(FileChannel.class);
        IOException busy = new IOException("busy");
        when(channel.lock()).thenThrow(busy);

        IOException thrown = assertThrows(IOException.class,
                () -> GenerationPublicationLock.acquire(directory, LOCK_FILE, ignored -> openLockFile(directory, channel)));

        assertSame(busy, thrown);
        verify(channel).close();
        acquireAndCloseOnAnotherThread(directory);
    }

    @Test
    public void channelCloseFailureAfterAFailedLockIsSuppressed() throws Exception {
        Path directory = folder.newFolder("history").toPath();
        FileChannel channel = mock(FileChannel.class);
        IOException busy = new IOException("busy");
        IOException closeFailure = new IOException("close");
        when(channel.lock()).thenThrow(busy);
        doThrow(closeFailure).when(channel).close();

        IOException thrown = assertThrows(IOException.class,
                () -> GenerationPublicationLock.acquire(directory, LOCK_FILE, ignored -> openLockFile(directory, channel)));

        assertSame(busy, thrown);
        assertArrayEquals(new Throwable[]{closeFailure}, thrown.getSuppressed());
        acquireAndCloseOnAnotherThread(directory);
    }

    @Test
    public void closingReleasesTheFileLockAndTheChannel() throws Exception {
        Path directory = folder.newFolder("history").toPath();
        FileChannel channel = mock(FileChannel.class);
        FileLock fileLock = mock(FileLock.class);
        when(channel.lock()).thenReturn(fileLock);

        GenerationPublicationLock.acquire(directory, LOCK_FILE, ignored -> openLockFile(directory, channel)).close();

        verify(fileLock).close();
        verify(channel).close();
    }

    @Test
    public void closeReportsTheFirstFailureAndStillReleasesTheProcessLock() throws Exception {
        Path directory = folder.newFolder("history").toPath();
        FileChannel channel = mock(FileChannel.class);
        FileLock fileLock = mock(FileLock.class);
        IOException unlockFailure = new IOException("unlock");
        IOException closeFailure = new IOException("close");
        when(channel.lock()).thenReturn(fileLock);
        doThrow(unlockFailure).when(fileLock).close();
        doThrow(closeFailure).when(channel).close();
        GenerationPublicationLock lock = GenerationPublicationLock.acquire(directory, LOCK_FILE,
                ignored -> openLockFile(directory, channel));

        IOException thrown = assertThrows(IOException.class, lock::close);

        assertSame(unlockFailure, thrown);
        assertArrayEquals(new Throwable[]{closeFailure}, thrown.getSuppressed());
        acquireAndCloseOnAnotherThread(directory);
    }

    @Test
    public void channelCloseFailureAloneIsReported() throws Exception {
        Path directory = folder.newFolder("history").toPath();
        FileChannel channel = mock(FileChannel.class);
        IOException closeFailure = new IOException("close");
        when(channel.lock()).thenReturn(mock(FileLock.class));
        doThrow(closeFailure).when(channel).close();
        GenerationPublicationLock lock = GenerationPublicationLock.acquire(directory, LOCK_FILE,
                ignored -> openLockFile(directory, channel));

        assertSame(closeFailure, assertThrows(IOException.class, lock::close));
    }

    @Test
    public void refusesALockPathThatIsNotARegularFile() throws Exception {
        Path directory = folder.newFolder("history").toPath();
        Files.createDirectory(directory.resolve(LOCK_FILE));
        FileChannel channel = mock(FileChannel.class);

        assertThrows(IOException.class, () -> GenerationPublicationLock.acquire(directory, LOCK_FILE, ignored -> channel));
        verify(channel).close();
    }

    /** The real lock file exists, as after a real open, while the channel stays the test's. */
    private static FileChannel openLockFile(Path directory, FileChannel channel) throws IOException {
        Files.write(directory.resolve(LOCK_FILE), new byte[0]);
        return channel;
    }

    private static void acquireAndCloseOnAnotherThread(Path directory) throws Exception {
        CompletableFuture.runAsync(() -> {
            try {
                GenerationPublicationLock.acquire(directory, LOCK_FILE).close();
            } catch (IOException failure) {
                throw new IllegalStateException(failure);
            }
        }).get(OTHER_THREAD_WAIT_SECONDS, TimeUnit.SECONDS);
    }
}
