package art.arcane.iris.platform.bukkit.nms;

import art.arcane.iris.world.task.J;
import art.arcane.volmlib.nativelib.terrain.NativeTerrainSnapshots;
import art.arcane.volmlib.nativelib.terrain.SnapshotPolicy;
import org.bukkit.World;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Consumer;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class CraftBukkitTerrainSnapshotsTest {
    private final World world = mock(World.class);
    @SuppressWarnings("unchecked")
    private final Consumer<World> chunkFlush = mock(Consumer.class);
    private final CraftBukkitTerrainSnapshots snapshots = new CraftBukkitTerrainSnapshots(chunkFlush);

    @Test
    public void flushWaitsForTheScheduledWorldSaveAndThenForItsChunkWrites() {
        try (var scheduler = mockStatic(J.class)) {
            CompletableFuture<Void> scheduled = new CompletableFuture<>();
            scheduler.when(() -> J.sfut(any(Runnable.class))).thenAnswer(invocation -> {
                invocation.getArgument(0, Runnable.class).run();
                return scheduled;
            });
            var flush = snapshots.flush(world, SavedTerrainSnapshotPolicy.INSTANCE);
            verify(world).save();
            assertFalse(flush.isDone());
            verifyNoInteractions(chunkFlush);
            scheduled.complete(null);
            flush.join();
            verify(chunkFlush).accept(world);
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    public void readsPersistedCoordinatesAndPropagatesMissingTerrain() throws IOException {
        File folder = new File("studio");
        when(world.getWorldFolder()).thenReturn(folder);
        SnapshotPolicy<String> policy = mock(SnapshotPolicy.class);
        var target = new SnapshotPolicy.CaptureTarget(folder.toPath(), -2, 7, -256, 640);
        var request = new NativeTerrainSnapshots.CaptureRequest(world, -2, 7, -256, 640);
        IOException missing = new IOException("missing terrain");
        when(policy.readPersisted(target)).thenReturn("saved").thenThrow(missing);
        assertEquals("saved", snapshots.capture(request, policy).join());
        assertSame(missing, assertThrows(CompletionException.class, () -> snapshots.capture(request, policy).join()).getCause());
    }
}
