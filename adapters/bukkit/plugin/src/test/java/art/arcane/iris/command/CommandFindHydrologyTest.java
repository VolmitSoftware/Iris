package art.arcane.iris.command;

import art.arcane.iris.Iris;
import art.arcane.iris.generation.hydrology.engine.HydrologyRuntime;
import art.arcane.iris.generation.hydrology.query.HydrologyFeatureRef;
import art.arcane.iris.generation.hydrology.query.HydrologySearchTimeoutException;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.hydrology.query.HydrologyFeatureType;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.localization.IrisLanguage;
import art.arcane.iris.platform.bukkit.BukkitPlatform;
import art.arcane.iris.platform.bukkit.plugin.VolmitSender;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.world.history.GenerationSemanticQueries;
import art.arcane.iris.world.task.Scheduler;
import art.arcane.volmlib.util.director.annotations.Director;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.junit.Test;
import org.mockito.MockedStatic;

import java.time.Duration;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.CALLS_REAL_METHODS;

public class CommandFindHydrologyTest {
    @Test
    public void riverCapturesPlayerStateOnTheOwningThread() throws Exception {
        assertTrue(CommandFind.class.getMethod("river", String.class, boolean.class)
                .getAnnotation(Director.class).sync());
    }

    @Test
    public void worldChangeDuringSearchDoesNotLoadOrTeleportIntoTheNewWorld() {
        try (Fixture fixture = new Fixture()) {
            fixture.command.river("river", true);
            when(fixture.player.getWorld()).thenReturn(mock(World.class));
            fixture.search.get().run();

            fixture.platform.verify(() -> BukkitPlatform.chunkAtAsync(any(World.class), anyInt(), anyInt(), eq(true)), never());
            fixture.platform.verify(() -> BukkitPlatform.teleportAsync(any(Player.class), any(Location.class)), never());
            verify(fixture.sender).sendMessage(contains("world changed"));
        }
    }

    @Test
    public void disconnectDuringSearchDoesNotLoadTheDestination() {
        try (Fixture fixture = new Fixture()) {
            fixture.command.river("river", true);
            when(fixture.player.isOnline()).thenReturn(false);
            fixture.search.get().run();

            fixture.platform.verify(() -> BukkitPlatform.chunkAtAsync(any(World.class), anyInt(), anyInt(), eq(true)), never());
        }
    }

    @Test
    public void worldChangeWhileLoadingTheDestinationCancelsTeleport() {
        try (Fixture fixture = new Fixture()) {
            fixture.command.river("river", true);
            fixture.search.get().run();
            when(fixture.player.getWorld()).thenReturn(mock(World.class));
            fixture.chunk.complete(mock(Chunk.class));

            fixture.platform.verify(() -> BukkitPlatform.teleportAsync(any(Player.class), any(Location.class)), never());
            verify(fixture.sender).sendMessage(contains("world changed"));
        }
    }

    @Test
    public void successIsReportedOnlyAfterTeleportCompletes() {
        try (Fixture fixture = new Fixture()) {
            fixture.command.river("river", true);
            fixture.search.get().run();
            fixture.chunk.complete(mock(Chunk.class));

            verify(fixture.sender, never()).sendMessage("teleported");
            fixture.teleport.complete(true);
            verify(fixture.sender).sendMessage("teleported");
        }
    }

    @Test
    public void rejectedTeleportReportsFailureWithoutSuccess() {
        try (Fixture fixture = new Fixture()) {
            fixture.command.river("river", true);
            fixture.search.get().run();
            fixture.chunk.complete(mock(Chunk.class));
            fixture.teleport.complete(false);

            verify(fixture.sender, never()).sendMessage("teleported");
            verify(fixture.sender).sendMessage(contains("Could not teleport"));
        }
    }

    @Test
    public void failedTeleportReportsTheFullCauseWithoutSuccess() {
        try (Fixture fixture = new Fixture()) {
            IllegalStateException failure = new IllegalStateException("destination unloaded");
            fixture.command.river("river", true);
            fixture.search.get().run();
            fixture.chunk.complete(mock(Chunk.class));
            fixture.teleport.completeExceptionally(failure);

            verify(fixture.sender, never()).sendMessage("teleported");
            verify(fixture.sender).sendMessage(contains("Could not teleport"));
            fixture.logging.verify(() -> IrisLogging.reportError(any(String.class), eq(failure)));
        }
    }

    @Test
    public void everyFeatureTypeIsSearchedOffTheCommandThreadAtTheRuntimeRadius() {
        for (HydrologyFeatureType type : HydrologyFeatureType.values()) {
            try (Fixture fixture = new Fixture()) {
                fixture.command.river(type.key(), false);
                fixture.queries.verify(() -> GenerationSemanticQueries.nearestRiver(any(), any(), anyInt(), anyInt(), anyInt(), any()),
                        never());
                fixture.search.get().run();

                fixture.queries.verify(() -> GenerationSemanticQueries.nearestRiver(eq(fixture.engine), eq(type), eq(0), eq(0),
                        eq(GenerationSemanticQueries.RIVER_SEARCH_DISTANCE), any()));
                verify(fixture.sender).sendMessage(contains("Found " + type.key().replace('_', ' ') + " at 32, 63, 32."));
            }
        }
    }

    @Test
    public void unknownTypeIsRejectedWithTheAcceptedTypesBeforeAnySearch() {
        try (Fixture fixture = new Fixture()) {
            fixture.command.river("surface", true);

            verify(fixture.sender).sendMessage(contains("Use one of: stream, river, major_river, cascade, waterfall, mouth, pond, lake, dam, sea_inlet, cave_pool, grotto."));
            assertNull(fixture.search.get());
        }
    }

    @Test
    public void aNewSearchSilentlyReplacesThePlayersRunningSearch() {
        try (Fixture fixture = new Fixture()) {
            fixture.command.river("pond", false);
            Runnable replaced = fixture.search.get();
            fixture.command.river("river", false);
            replaced.run();

            fixture.queries.verify(() -> GenerationSemanticQueries.nearestRiver(any(), eq(HydrologyFeatureType.POND), anyInt(), anyInt(),
                    anyInt(), any()), never());
            fixture.search.get().run();
            verify(fixture.sender).sendMessage(contains("Found river at 32, 63, 32."));
            verify(fixture.sender, never()).sendMessage(contains("Found pond"));
            verify(fixture.sender, never()).sendMessage(contains("Could not search"));
        }
    }

    @Test
    public void disabledTypeIsReportedWithItsReason() throws Exception {
        try (Fixture fixture = new Fixture()) {
            fixture.searchForReal();
            when(fixture.runtime.unavailable(HydrologyFeatureType.LAKE)).thenReturn(Optional.of("hydrology.lakes is disabled"));
            fixture.command.river("lake", true);
            fixture.search.get().run();

            verify(fixture.sender).sendMessage(contains("No lake forms in this dimension: hydrology.lakes is disabled."));
            verify(fixture.runtime, never()).nearestFeature(anyInt(), anyInt(), any(), anyInt(), any(), any());
        }
    }

    @Test
    public void stoppedSearchReportsTheNearestWaterWithoutTeleporting() throws Exception {
        try (Fixture fixture = new Fixture()) {
            fixture.searchForReal();
            IrisDimension dimension = mock(IrisDimension.class);
            when(fixture.engine.getDimension()).thenReturn(dimension);
            when(dimension.getMinHeight()).thenReturn(-64);
            when(fixture.runtime.nearestFeature(anyInt(), anyInt(), any(), anyInt(), any(), any())).thenThrow(
                    new HydrologySearchTimeoutException(Duration.ofSeconds(30L), new HydrologyFeatureRef(1L, HydrologyFeatureType.RIVER, 32, 127, 32)));
            fixture.command.river("river", true);
            fixture.search.get().run();

            verify(fixture.sender).sendMessage(contains("Stopped searching for the nearest river after 30 seconds. The nearest river found so "
                    + "far is at 32, 63, 32; a nearer one may exist."));
            fixture.platform.verify(() -> BukkitPlatform.chunkAtAsync(any(World.class), anyInt(), anyInt(), eq(true)), never());
            fixture.platform.verify(() -> BukkitPlatform.teleportAsync(any(Player.class), any(Location.class)), never());
        }
    }

    @Test
    public void deliveryFailureIsReportedInsteadOfLost() {
        try (Fixture fixture = new Fixture()) {
            LinkageError failure = new LinkageError("sender gone");
            doThrow(failure).when(fixture.sender).sendMessage(contains("Found river"));
            fixture.command.river("river", false);
            fixture.search.get().run();

            fixture.logging.verify(() -> IrisLogging.reportError(any(String.class), eq(failure)));
            verify(fixture.sender).sendMessage(contains("Could not search for river: LinkageError - sender gone"));
        }
    }

    @Test
    public void missingCavePoolIsReportedAsNotFoundInGeneratedChunks() {
        try (Fixture fixture = new Fixture()) {
            fixture.searchForReal();
            fixture.command.river("cave_pool", true);
            fixture.search.get().run();

            verify(fixture.sender).sendMessage(contains("Searching generated chunks for the nearest cave pool within 7168 blocks"));
            verify(fixture.sender).sendMessage(contains("No cave pool found in generated chunks within 7168 blocks."));
        }
    }

    @Test
    public void missingFeatureIsReportedAsNotFound() {
        try (Fixture fixture = new Fixture()) {
            fixture.searchForReal();
            fixture.command.river("sea_inlet", true);
            fixture.search.get().run();

            verify(fixture.sender).sendMessage(contains("No sea inlet found within 7168 blocks."));
            fixture.platform.verify(() -> BukkitPlatform.chunkAtAsync(any(World.class), anyInt(), anyInt(), eq(true)), never());
        }
    }

    @Test
    public void plannerFailureIsReportedAsAnErrorNotAsNotFound() {
        try (Fixture fixture = new Fixture()) {
            IllegalStateException failure = new IllegalStateException("window planner exploded");
            fixture.queries.when(() -> GenerationSemanticQueries.nearestRiver(eq(fixture.engine), any(), eq(0), eq(0), anyInt(), any()))
                    .thenThrow(failure);
            fixture.command.river("lake", true);
            fixture.search.get().run();

            verify(fixture.sender).sendMessage(contains("Could not search for lake: IllegalStateException - window planner exploded"));
            verify(fixture.sender, never()).sendMessage(contains("No lake found"));
            fixture.logging.verify(() -> IrisLogging.reportError(any(String.class), eq(failure)));
        }
    }

    private static final class Fixture implements AutoCloseable {
        private final CommandFind command = mock(CommandFind.class, CALLS_REAL_METHODS);
        private final Engine engine = mock(Engine.class);
        private final IrisComplex complex = mock(IrisComplex.class);
        private final HydrologyRuntime runtime = mock(HydrologyRuntime.class);
        private final Player player = mock(Player.class);
        private final World world = mock(World.class);
        private final VolmitSender sender = mock(VolmitSender.class);
        private final AtomicReference<Runnable> search = new AtomicReference<>();
        private final CompletableFuture<Chunk> chunk = new CompletableFuture<>();
        private final CompletableFuture<Boolean> teleport = new CompletableFuture<>();
        private final MockedStatic<Scheduler> scheduler = mockStatic(Scheduler.class);
        private final MockedStatic<BukkitPlatform> platform = mockStatic(BukkitPlatform.class);
        private final MockedStatic<GenerationSemanticQueries> queries = mockStatic(GenerationSemanticQueries.class, CALLS_REAL_METHODS);
        private final MockedStatic<IrisLanguage> language = mockStatic(IrisLanguage.class, invocation -> "teleported");
        private final MockedStatic<Iris> iris = mockStatic(Iris.class);
        private final MockedStatic<IrisLogging> logging = mockStatic(IrisLogging.class);

        private Fixture() {
            doReturn(engine).when(command).engine();
            doReturn(player).when(command).player();
            doReturn(sender).when(command).sender();
            when(engine.getComplex()).thenReturn(complex);
            when(complex.getHydrologyRuntime()).thenReturn(runtime);
            when(player.getUniqueId()).thenReturn(UUID.randomUUID());
            when(player.getWorld()).thenReturn(world);
            when(player.getLocation()).thenReturn(new Location(world, 0, 70, 0));
            when(player.isOnline()).thenReturn(true);
            when(world.getMinHeight()).thenReturn(-64);
            when(world.getMaxHeight()).thenReturn(320);
            scheduler.when(() -> Scheduler.a(any(Runnable.class))).thenAnswer(invocation -> {
                search.set(invocation.getArgument(0));
                return null;
            });
            scheduler.when(() -> Scheduler.runEntity(eq(player), any(Runnable.class))).thenAnswer(invocation -> {
                invocation.<Runnable>getArgument(1).run();
                return true;
            });
            scheduler.when(() -> Scheduler.runRegion(any(World.class), anyInt(), anyInt(), any(Runnable.class))).thenAnswer(invocation -> {
                invocation.<Runnable>getArgument(3).run();
                return true;
            });
            platform.when(() -> BukkitPlatform.chunkAtAsync(any(World.class), anyInt(), anyInt(), eq(true))).thenReturn(chunk);
            platform.when(() -> BukkitPlatform.teleportAsync(eq(player), any(Location.class))).thenReturn(teleport);
            queries.when(() -> GenerationSemanticQueries.nearestRiver(eq(engine), any(), eq(0), eq(0), anyInt(), any()))
                    .thenReturn(new GenerationSemanticQueries.RiverSearch.Found(new GenerationSemanticQueries.RiverResult(
                            GenerationSemanticQueries.RiverSource.ACTIVE_PREDICTION,
                            HydrologyFeatureType.RIVER, 1L, 32, 63, 32, OptionalLong.empty())));
        }

        private void searchForReal() {
            queries.when(() -> GenerationSemanticQueries.nearestRiver(eq(engine), any(), eq(0), eq(0), anyInt(), any()))
                    .thenCallRealMethod();
        }

        @Override
        public void close() {
            logging.close();
            iris.close();
            language.close();
            queries.close();
            platform.close();
            scheduler.close();
        }
    }
}
