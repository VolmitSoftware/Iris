package art.arcane.iris.studio.object;

import art.arcane.iris.generation.runtime.IrisEngine;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.platform.bukkit.nms.INMS;
import art.arcane.iris.platform.bukkit.nms.INMSBinding;
import art.arcane.iris.platform.generation.BukkitChunkGenerator;
import art.arcane.iris.studio.object.StudioOpenCoordinator.StudioOpenProgress;
import art.arcane.iris.world.IrisCreator;
import art.arcane.iris.world.IrisToolbelt;
import art.arcane.iris.world.IrisWorldStorage;
import art.arcane.iris.world.runtime.EntryTerrain;
import art.arcane.iris.world.runtime.WorldRuntimeControlService;
import art.arcane.iris.world.task.J;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.mockito.InOrder;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Supplier;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class StudioOpenStagesTest {
    @Rule
    public TemporaryFolder temporary = new TemporaryFolder();

    private final World world = mock(World.class);
    private final Player player = mock(Player.class);
    private final IrisEngine engine = mock(IrisEngine.class);
    private final BukkitChunkGenerator generator = mock(BukkitChunkGenerator.class);
    private final WorldRuntimeControlService runtime = mock(WorldRuntimeControlService.class);
    private final AtomicInteger generated = new AtomicInteger();
    private final CompletableFuture<Chunk> chunks = new CompletableFuture<>();
    private final CompletableFuture<Void> structures = new CompletableFuture<>();
    private final List<StudioOpenProgress> reported = new ArrayList<>();

    @Test(timeout = 20_000L)
    public void thePlayerIsTeleportedOnlyOntoGeneratedChunks() throws Exception {
        CompletableFuture<StudioOpenCoordinator.StudioOpenResult> opened = open("Steve", progress -> {
            EntryTerrain.Progress entry = progress.entry();
            if (entry == null) {
                return;
            }
            verify(runtime, never()).teleportInMode(any(), any(), any());
            if (entry.stage() == EntryTerrain.Stage.PLAN_STRUCTURES) {
                structures.complete(null);
                generated.set(12);
            } else if (entry.generated() == 12) {
                generated.set(49);
            } else {
                chunks.complete(mock(Chunk.class));
            }
        });

        assertTrue(opened.isDone());
        assertEquals(world, opened.get().world());
        assertEquals(List.of("resolve_dimension", "prepare_world_pack", "prepare_generator", "PLAN_STRUCTURES 0 / 49",
                        "GENERATE_CHUNKS 12 / 49", "GENERATE_CHUNKS 49 / 49", "teleport_player", "finalize_open"),
                reported.stream().map(StudioOpenStagesTest::describe).toList());
        double shown = 0D;
        for (StudioOpenProgress progress : reported) {
            assertTrue(describe(progress), progress.progress() >= shown);
            shown = progress.progress();
        }
        InOrder order = inOrder(engine, generator, runtime);
        order.verify(engine).awaitGenerationCacheWarm();
        order.verify(engine).prepareStructures(any(), any());
        order.verify(runtime).requestChunkAsync(world, 0, 0, true, true);
        order.verify(runtime).teleportInMode(eq(player), any(), eq(GameMode.SPECTATOR));
        verify(generator).endStudioEntryBootstrap();
    }

    @Test(timeout = 20_000L)
    public void aStudioNobodyEntersGeneratesNothing() throws Exception {
        CompletableFuture<StudioOpenCoordinator.StudioOpenResult> opened = open(null, progress -> { });

        assertTrue(opened.isDone());
        assertFalse(opened.isCompletedExceptionally());
        verify(runtime, never()).requestChunkAsync(any(), anyInt(), anyInt(), anyBoolean(), anyBoolean());
        assertFalse(reported.stream().anyMatch(progress -> progress.stage().equals("teleport_player")));
    }

    private CompletableFuture<StudioOpenCoordinator.StudioOpenResult> open(
            String playerName, Consumer<StudioOpenProgress> observer) throws Exception {
        Location spawn = new Location(world, 0.5D, 96D, 0.5D);
        when(world.getName()).thenReturn("studio");
        when(player.getName()).thenReturn("Steve");
        when(engine.getGenerated()).thenAnswer(invocation -> generated.get());
        when(engine.prepareStructures(any(), any())).thenReturn(structures);
        when(generator.getEngine()).thenReturn(engine);
        when(generator.getInitialSpawnLocation(world)).thenReturn(spawn);
        when(runtime.resolveEntryAnchor(world)).thenReturn(spawn);
        when(runtime.requestChunkAsync(eq(world), anyInt(), anyInt(), eq(true), eq(true))).thenReturn(chunks);
        when(runtime.teleportInMode(any(), any(), any())).thenReturn(CompletableFuture.completedFuture(true));
        IrisCreator creator = mock(IrisCreator.class, Mockito.RETURNS_SELF);
        when(creator.create()).thenAnswer(invocation -> {
            report(observer, new StudioOpenProgress(0.26D, "prepare_world_pack", null));
            return world;
        });
        INMSBinding nms = mock(INMSBinding.class);
        when(nms.completeStudioStructureBootstrap(world)).thenReturn(CompletableFuture.completedFuture(null));
        try (MockedStatic<INMS> binding = mockStatic(INMS.class);
             MockedStatic<Bukkit> server = mockStatic(Bukkit.class);
             MockedStatic<IrisToolbelt> toolbelt = mockStatic(IrisToolbelt.class);
             MockedStatic<IrisWorldStorage> storage = mockStatic(IrisWorldStorage.class);
             MockedStatic<WorldRuntimeControlService> control = mockStatic(WorldRuntimeControlService.class);
             MockedStatic<J> scheduling = mockStatic(J.class)) {
            binding.when(INMS::get).thenReturn(nms);
            server.when(() -> Bukkit.getPlayerExact("Steve")).thenReturn(player);
            toolbelt.when(() -> IrisToolbelt.getDimension("overworld")).thenReturn(mock(IrisDimension.class));
            toolbelt.when(IrisToolbelt::createWorld).thenReturn(creator);
            toolbelt.when(() -> IrisToolbelt.access(world)).thenReturn(generator);
            storage.when(IrisWorldStorage::levelRoot).thenReturn(temporary.getRoot());
            control.when(WorldRuntimeControlService::get).thenReturn(runtime);
            scheduling.when(() -> J.aBukkit(any(Runnable.class))).thenAnswer(invocation -> {
                invocation.getArgument(0, Runnable.class).run();
                return null;
            });
            scheduling.when(() -> J.sfut(any(Runnable.class))).thenAnswer(invocation -> {
                invocation.getArgument(0, Runnable.class).run();
                return CompletableFuture.completedFuture(null);
            });
            scheduling.when(() -> J.sfut(any(Supplier.class))).thenAnswer(invocation ->
                    CompletableFuture.completedFuture(invocation.getArgument(0, Supplier.class).get()));
            return StudioOpenCoordinator.get().open(new StudioOpenCoordinator.StudioOpenRequest(
                    "overworld", null, null, 1337L, "studio", playerName,
                    StudioOpenCoordinator.StudioOpenKind.STANDARD, true,
                    progress -> report(observer, progress), null, System.nanoTime()));
        }
    }

    private void report(Consumer<StudioOpenProgress> observer, StudioOpenProgress progress) {
        reported.add(progress);
        observer.accept(progress);
    }

    private static String describe(StudioOpenProgress progress) {
        EntryTerrain.Progress entry = progress.entry();
        return entry == null ? progress.stage() : entry.stage() + " " + entry.generated() + " / " + entry.total();
    }
}
