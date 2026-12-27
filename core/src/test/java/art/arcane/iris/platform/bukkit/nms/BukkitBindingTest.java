package art.arcane.iris.platform.bukkit.nms;

import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisDimensionRuntimeContract;
import art.arcane.iris.world.IrisEnvironment;
import art.arcane.volmlib.nativelib.terrain.BukkitTerrainBuffer;
import art.arcane.volmlib.nativelib.terrain.NativeGenerationRegistry;
import art.arcane.volmlib.nativelib.terrain.NativeTerrainAccess;
import art.arcane.volmlib.nativelib.terrain.NativeTerrainSnapshots;
import art.arcane.volmlib.nativelib.terrain.NativeWorldGeneration;
import art.arcane.volmlib.nativelib.terrain.NativeWorldLifecycleFactory;
import org.bukkit.Chunk;
import org.bukkit.World;
import org.junit.Test;

import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class BukkitBindingTest {
    @Test
    public void chunkCapabilitiesOverrideLimitedBindingDefaults() {
        Fixture fixture = new Fixture();
        World world = mock(World.class);
        when(fixture.terrain.pollChunkTask(world)).thenReturn(true);
        assertTrue(fixture.binding.pollChunkTask(world));
        fixture.binding.flushChunkIO(world);
        verify(fixture.terrain).flushChunkIO(world);
        Chunk chunk = mock(Chunk.class);
        fixture.binding.markUnsaved(chunk);
        verify(fixture.terrain).markUnsaved(chunk);
        fixture.binding.resetBlockEntities(chunk);
        verify(fixture.terrain).resetBlockEntities(chunk);
        CompletableFuture<NativeTerrainAccess.ReferencedStructures> structures = new CompletableFuture<>();
        when(fixture.terrain.referencedStructures(chunk)).thenReturn(structures);
        assertSame(structures, fixture.binding.referencedStructures(chunk));
        NativeTerrainAccess.ReferencedStructures references = mock(NativeTerrainAccess.ReferencedStructures.class);
        NativeTerrainAccess.ReplacedSurroundings surroundings = mock(NativeTerrainAccess.ReplacedSurroundings.class);
        fixture.binding.placeContent(references, surroundings);
        verify(fixture.terrain).placeContent(references, surroundings);
        Supplier<BukkitTerrainBuffer> terrain = () -> null;
        fixture.binding.replacedGround(world, 2, 3, terrain);
        verify(fixture.terrain).replacedGround(world, 2, 3, terrain);
        fixture.binding.rememberBiomes(chunk);
        verify(fixture.terrain).rememberBiomes(chunk);
        fixture.binding.requestSavedChunk(world, 2, 3);
        verify(fixture.terrain).requestSavedChunk(world, 2, 3);
    }

    @Test
    public void lifecycleCapabilitiesOverrideLimitedBindingDefaults() {
        Fixture fixture = new Fixture();
        when(fixture.lifecycle.isServerStopping()).thenReturn(true);
        assertTrue(fixture.binding.isServerStopping());
        fixture.binding.initializeLifecycle(getClass().getClassLoader());
        verify(fixture.lifecycle).initializeLifecycle(getClass().getClassLoader());
        fixture.binding.deferPluginClassLoaderClose();
        fixture.binding.releasePluginClassLoaderClose();
        verify(fixture.lifecycle).deferPluginClassLoaderClose();
        verify(fixture.lifecycle).releasePluginClassLoaderClose();
    }

    @Test
    public void limitedBindingRejectsClassLoaderProtectionAndUsesSynchronousShutdown() {
        INMSBinding binding = mock(INMSBinding.class, CALLS_REAL_METHODS);
        assertFalse(binding.isServerStopping());
        assertThrows(IllegalStateException.class,
                () -> binding.initializeLifecycle(getClass().getClassLoader()));
        assertThrows(IllegalStateException.class, binding::deferPluginClassLoaderClose);
    }

    @Test
    public void injectAttachesVanillaSpawnersOnlyToOverworldEnvironments() throws NoSuchFieldException, IllegalAccessException {
        Fixture fixture = new Fixture();
        World overworld = injectedWorld(fixture, IrisEnvironment.NORMAL);
        World nether = injectedWorld(fixture, IrisEnvironment.NETHER);
        verify(fixture.generation).attachOverworldSpawners(overworld);
        verify(fixture.generation, never()).attachOverworldSpawners(nether);
    }

    private static World injectedWorld(Fixture fixture, IrisEnvironment environment) throws NoSuchFieldException, IllegalAccessException {
        IrisDimension dimension = new IrisDimension();
        dimension.setLoadKey(environment.name().toLowerCase(Locale.ROOT));
        dimension.setEnvironment(environment);
        IrisDimensionRuntimeContract contract = IrisDimensionRuntimeContract.expected(dimension, "iris");
        Engine engine = mock(Engine.class);
        when(engine.getDimension()).thenReturn(dimension);
        World world = mock(World.class);
        when(world.getMinHeight()).thenReturn(contract.minHeight());
        when(world.getMaxHeight()).thenReturn(contract.minHeight() + contract.height());
        when(fixture.generation.dimension(world)).thenReturn(new NativeWorldGeneration.Dimension(contract.typeKey(),
                contract.minHeight(), contract.height(), contract.logicalHeight(), contract.minHeight(), contract.height()));
        fixture.binding.inject(1L, engine, world);
        return world;
    }

    private static final class Fixture {
        private final NativeWorldGeneration generation = mock(NativeWorldGeneration.class);
        private final NativeTerrainAccess terrain = mock(NativeTerrainAccess.class);
        private final NativeWorldLifecycleFactory.Controller lifecycle = mock(NativeWorldLifecycleFactory.Controller.class);
        private final BukkitBinding binding;

        private Fixture() {
            when(generation.lifecycle(BukkitWorldLifecyclePolicy.INSTANCE)).thenReturn(lifecycle);
            binding = new BukkitBinding(new BukkitBinding.Capabilities(terrain, generation,
                    mock(NativeTerrainSnapshots.class), mock(NativeGenerationRegistry.class)));
        }
    }
}
