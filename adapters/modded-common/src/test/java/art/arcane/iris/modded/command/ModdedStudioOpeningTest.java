package art.arcane.iris.modded.command;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.modded.IrisModdedChunkGenerator;
import art.arcane.iris.modded.ModdedDimensionCreations;
import art.arcane.iris.modded.ModdedDimensionManager;
import art.arcane.iris.modded.ModdedScheduler;
import art.arcane.iris.modded.ModdedStudioStage;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.ResourceLoader;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeCommandBossBar;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeCommandSource;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeCommandText;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeModdedServer;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeProtocolPlayer;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeWorldGenerators;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeWorldTeleport;
import art.arcane.volmlib.nativelib.terrain.NativeWorld;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import org.junit.After;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;
import org.mockito.invocation.InvocationOnMock;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyFloat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class ModdedStudioOpeningTest {
    private static final String STUDIO = "irisworldgen:studio_builder";
    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-00000000000a");

    @Rule
    public TemporaryFolder temporary = new TemporaryFolder();

    private final NativeModdedServer server = mock(NativeModdedServer.class);
    private final NativeCommandSource source = mock(NativeCommandSource.class);
    private final NativeWorld studio = mock(NativeWorld.class);
    private final Engine engine = mock(Engine.class);
    private final IrisModdedChunkGenerator generator = mock(IrisModdedChunkGenerator.class);
    private final ModdedScheduler scheduler = mock(ModdedScheduler.class);
    private final Map<UUID, String> studios = new HashMap<>();
    private final List<Runnable> serverTasks = new ArrayList<>();
    private final List<Runnable> nextTick = new ArrayList<>();
    private final List<String> titles = new ArrayList<>();
    private final CompletableFuture<Void> created = new CompletableFuture<>();
    private final CompletableFuture<Boolean> arrival = new CompletableFuture<>();
    private final CompletableFuture<Void> structures = new CompletableFuture<>();
    private IrisSettings previousSettings;
    private MockedStatic<ModdedPackCommands> packs;
    private MockedStatic<IrisData> data;
    private MockedStatic<ModdedDimensionManager> dimensions;
    private MockedStatic<ModdedDimensionCreations> creations;
    private MockedStatic<NativeWorldGenerators> generators;
    private MockedStatic<NativeWorldTeleport> teleport;
    private MockedConstruction<NativeCommandBossBar> bars;
    private Consumer<ModdedStudioStage> stages;

    @BeforeClass
    public static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Before
    @SuppressWarnings("unchecked")
    public void prepare() throws Exception {
        previousSettings = IrisSettings.settings;
        IrisSettings.settings = new IrisSettings();
        File root = temporary.newFolder("packs");
        Files.createDirectories(root.toPath().resolve("demo/dimensions"));
        Files.writeString(root.toPath().resolve("demo/dimensions/demo.json"), "{}");
        when(source.server()).thenReturn(server);
        when(source.playerId()).thenReturn(OWNER);
        when(server.player(OWNER)).thenReturn(mock(NativeProtocolPlayer.class));
        doAnswer((InvocationOnMock invocation) -> serverTasks.add(invocation.getArgument(0))).when(server).execute(any());
        when(scheduler.asyncIfRunning(any(), any())).thenAnswer((InvocationOnMock invocation) -> {
            invocation.<Runnable>getArgument(0).run();
            return true;
        });
        doAnswer((InvocationOnMock invocation) -> nextTick.add(invocation.getArgument(0)))
                .when(scheduler).laterGlobal(any(), anyInt());
        when(generator.commandEngine()).thenReturn(engine);
        when(engine.prepareStructures(any(), any())).thenReturn(structures);
        when(engine.getMinHeight()).thenReturn(-64);
        when(engine.getHeight(8, 8, false)).thenReturn(130);

        packs = mockStatic(ModdedPackCommands.class);
        packs.when(ModdedPackCommands::packsRoot).thenReturn(root);
        ResourceLoader<IrisDimension> loader = mock(ResourceLoader.class);
        when(loader.load("demo")).thenReturn(mock(IrisDimension.class));
        IrisData pack = mock(IrisData.class);
        when(pack.getDimensionLoader()).thenReturn(loader);
        data = mockStatic(IrisData.class);
        data.when(() -> IrisData.get(any(File.class))).thenReturn(pack);
        dimensions = mockStatic(ModdedDimensionManager.class);
        creations = mockStatic(ModdedDimensionCreations.class);
        creations.when(() -> ModdedDimensionCreations.createStudio(eq(server), eq(STUDIO), eq("demo"), anyLong(), any()))
                .thenAnswer((InvocationOnMock invocation) -> {
                    stages = invocation.getArgument(4);
                    return created;
                });
        generators = mockStatic(NativeWorldGenerators.class);
        generators.when(() -> NativeWorldGenerators.find(studio, IrisModdedChunkGenerator.class)).thenReturn(generator);
        teleport = mockStatic(NativeWorldTeleport.class);
        teleport.when(() -> NativeWorldTeleport.teleport(any(), any(), anyInt())).thenReturn(arrival);
        bars = mockConstruction(NativeCommandBossBar.class, (NativeCommandBossBar bar, MockedConstruction.Context context) ->
                doAnswer((InvocationOnMock invocation) -> titles.add(invocation.<NativeCommandText>getArgument(0).getString()))
                        .when(bar).update(any(), anyFloat(), anyBoolean()));
    }

    @After
    public void release() {
        bars.close();
        teleport.close();
        generators.close();
        creations.close();
        dimensions.close();
        data.close();
        packs.close();
        IrisSettings.settings = previousSettings;
    }

    @Test
    public void theBarNamesTheRunningStageUntilThePlayerArrives() {
        CompletableFuture<Void> opened = open();
        tick();
        stages.accept(ModdedStudioStage.LEVEL);
        tick();
        stages.accept(ModdedStudioStage.GENERATOR);
        tick();
        finishCreation();
        tick();
        structures.complete(null);
        when(engine.getGenerated()).thenReturn(12);
        tick();

        assertFalse(opened.isDone());
        assertEquals(List.of("Preparing world pack", "Preparing world pack", "Creating world", "Preparing generator",
                "Planning structures", "Generating 12 / 49 chunks"), titles);

        arrival.complete(true);
        runServerTasks();
        tick();

        assertTrue(opened.isDone());
        assertFalse(opened.isCompletedExceptionally());
        assertEquals(6, titles.size());
        verify(bars.constructed().getFirst()).close();
        assertEquals(Map.of(OWNER, STUDIO), studios);
    }

    @Test
    public void thePlayerMovesOnceTheChunksAroundTheEntryAreFinished() {
        open();
        finishCreation();

        teleport.verify(() -> NativeWorldTeleport.teleport(any(), any(NativeWorldTeleport.Destination.class), eq(1)));
    }

    @Test
    public void aStudioWithoutAnEngineIsRemoved() {
        when(generator.commandEngine()).thenReturn(null);

        CompletableFuture<Void> opened = open();
        finishCreation();

        assertEquals("Studio engine is unavailable for " + STUDIO + ".", opened.exceptionNow().getMessage());
        dimensions.verify(() -> ModdedDimensionManager.remove(server, STUDIO, true));
        assertTrue(studios.isEmpty());
    }

    @Test
    public void aStudioStaysOpenWhenOnlyTheTeleportFails() {
        IllegalStateException failure = new IllegalStateException("no safe place");

        CompletableFuture<Void> opened = open();
        finishCreation();
        arrival.completeExceptionally(failure);
        runServerTasks();

        assertSame(failure, opened.exceptionNow());
        dimensions.verify(() -> ModdedDimensionManager.remove(any(), any(), anyBoolean()), never());
        assertEquals(Map.of(OWNER, STUDIO), studios);
        verify(bars.constructed().getFirst()).close();
    }

    @Test
    public void aConsoleStudioGeneratesNothing() {
        when(source.playerId()).thenReturn(null);
        when(studio.minHeight()).thenReturn(-64);
        when(studio.maxHeight()).thenReturn(320);

        CompletableFuture<Void> opened = open();
        finishCreation();

        assertTrue(opened.isDone());
        assertFalse(opened.isCompletedExceptionally());
        assertTrue(bars.constructed().isEmpty());
        verify(engine, never()).prepareStructures(any(), any());
        teleport.verifyNoInteractions();
    }

    @Test
    public void aRefusedDimensionClosesTheBar() {
        IllegalStateException failure = new IllegalStateException("dimension type missing");

        CompletableFuture<Void> opened = open();
        created.completeExceptionally(failure);
        runServerTasks();

        assertSame(failure, opened.exceptionNow());
        assertTrue(studios.isEmpty());
        verify(bars.constructed().getFirst()).close();
    }

    private CompletableFuture<Void> open() {
        CompletableFuture<Void> opened = new ModdedStudioOpening(
                new ModdedStudioOpening.Request(source, server, OWNER, STUDIO, "demo", 1337L), scheduler, studios).open();
        runServerTasks();
        return opened;
    }

    private void finishCreation() {
        dimensions.when(() -> ModdedDimensionManager.level(server, STUDIO)).thenReturn(studio);
        created.complete(null);
        runServerTasks();
    }

    private void tick() {
        List<Runnable> due = List.copyOf(nextTick);
        nextTick.clear();
        due.forEach(Runnable::run);
    }

    private void runServerTasks() {
        while (!serverTasks.isEmpty()) {
            serverTasks.removeFirst().run();
        }
    }
}
