package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.runtime.MarkerSpawnScanner.PreparedMarkerSpawn;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.ResourceLoader;
import art.arcane.iris.platform.bukkit.plugin.Chunks;
import art.arcane.iris.testsupport.PlatformBinding;
import art.arcane.iris.world.IrisWorld;
import art.arcane.iris.world.entity.IrisMarker;
import art.arcane.iris.world.entity.IrisSpawner;
import art.arcane.iris.world.history.GenerationHistoryRuntimeRouter;
import art.arcane.iris.world.history.SavedBiomeRuntime;
import art.arcane.iris.world.history.SavedBiomeUnavailableException;
import art.arcane.iris.world.task.J;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.function.Consumer4;
import art.arcane.volmlib.util.mantle.runtime.Mantle;
import art.arcane.volmlib.util.matter.Matter;
import art.arcane.volmlib.util.matter.MatterMarker;
import org.bukkit.Chunk;
import org.bukkit.World;
import org.junit.ClassRule;
import org.junit.Test;
import org.mockito.MockedStatic;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

public class MarkerSpawnScannerTest {
    @ClassRule
    public static final PlatformBinding PLATFORM = PlatformBinding.mockPlatform();

    @Test
    @SuppressWarnings("unchecked")
    public void inhabitantsWaitForTheSavedBiomesInsteadOfGivingUp() {
        IrisEngine engine = mock(IrisEngine.class);
        IrisWorldManager manager = mock(IrisWorldManager.class);
        GenerationHistoryRuntimeRouter router = mock(GenerationHistoryRuntimeRouter.class);
        SavedBiomeRuntime biomes = mock(SavedBiomeRuntime.class);
        Mantle<Matter> mantle = mock(Mantle.class);
        BiomeEnvironment environment = mock(BiomeEnvironment.class);
        IrisData data = mock(IrisData.class);
        ResourceLoader<IrisMarker> markers = mock(ResourceLoader.class);
        ResourceLoader<IrisSpawner> spawners = mock(ResourceLoader.class);
        World world = mock(World.class);
        Chunk chunk = mock(Chunk.class);
        IrisSpawner spawner = new IrisSpawner();
        IrisMarker marker = new IrisMarker().setEmptyAbove(false).setSpawners(new KList<String>().qadd("buildings/villager"));
        AtomicBoolean loaded = new AtomicBoolean();
        CompletableFuture<SavedBiomeRuntime.ReadSession> reading = new CompletableFuture<>();
        Queue<Runnable> async = new ArrayDeque<>();
        List<PreparedMarkerSpawn> spawns = new ArrayList<>();

        when(chunk.getX()).thenReturn(2);
        when(chunk.getZ()).thenReturn(-1);
        when(chunk.getWorld()).thenReturn(world);
        when(world.isChunkLoaded(2, -1)).thenReturn(true);
        when(world.getChunkAt(2, -1)).thenReturn(chunk);
        when(manager.getEngine()).thenReturn(engine);
        when(manager.getMantle()).thenReturn(mantle);
        when(manager.managedTask(anyString(), any(Runnable.class), any(Runnable.class)))
                .thenAnswer(invocation -> invocation.getArgument(1));
        when(engine.getWorld()).thenReturn(IrisWorld.builder().minHeight(-256).maxHeight(512).build());
        when(engine.getGenerationHistoryRuntimeRouter()).thenReturn(Optional.of(router));
        when(router.biomes()).thenReturn(biomes);
        when(biomes.readChunkAsync(2, -1)).thenReturn(reading);
        doAnswer(invocation -> {
            if (!loaded.get()) {
                throw new SavedBiomeUnavailableException("Loading", true);
            }
            return null;
        }).when(biomes).prepareChunk(2, -1);
        when(engine.getBiomeEnvironment(anyInt(), anyInt(), anyInt())).thenReturn(environment);
        when(environment.data()).thenReturn(data);
        when(data.getMarkerLoader()).thenReturn(markers);
        when(data.getSpawnerLoader()).thenReturn(spawners);
        when(markers.load("buildings/villager")).thenReturn(marker);
        when(spawners.load("buildings/villager")).thenReturn(spawner);
        doAnswer(invocation -> {
            invocation.<Consumer4<Integer, Integer, Integer, MatterMarker>>getArgument(3)
                    .accept(5, 331, 7, new MatterMarker("buildings/villager"));
            return null;
        }).when(mantle).iterateChunk(eq(2), eq(-1), eq(MatterMarker.class), any());

        try (MockedStatic<J> scheduling = mockStatic(J.class); MockedStatic<Chunks> chunks = mockStatic(Chunks.class)) {
            scheduling.when(() -> J.a(any(Runnable.class))).thenAnswer(invocation -> {
                async.add(invocation.getArgument(0));
                return null;
            });
            scheduling.when(() -> J.runRegion(eq(world), eq(2), eq(-1), any(Runnable.class))).thenAnswer(invocation -> {
                invocation.<Runnable>getArgument(3).run();
                return true;
            });
            chunks.when(() -> Chunks.isSafe(world, 2, -1)).thenReturn(true);

            new MarkerSpawnScanner(manager).scanMarkerSpawners(chunk, true, spawns::addAll);
            async.remove().run();
            assertTrue(async.isEmpty());
            assertTrue(spawns.isEmpty());

            loaded.set(true);
            reading.complete(null);
            async.remove().run();
        }

        assertEquals(1, spawns.size());
        assertEquals(75, spawns.getFirst().position().getY());
        assertTrue(spawns.getFirst().spawners().contains(spawner));
    }
}
