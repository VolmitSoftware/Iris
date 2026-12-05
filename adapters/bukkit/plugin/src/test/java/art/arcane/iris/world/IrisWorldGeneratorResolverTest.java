package art.arcane.iris.world;

import art.arcane.iris.pack.PackValidation;
import art.arcane.iris.testsupport.UnboundNms;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.Iris;
import art.arcane.iris.world.lifecycle.WorldLifecycleStaging;
import art.arcane.iris.pack.validation.CompatAction;
import art.arcane.iris.pack.validation.CompatFinding;
import art.arcane.iris.pack.validation.CompatRegistry;
import art.arcane.iris.integration.ExternalDataService;
import art.arcane.iris.pack.BrokenPackException;
import art.arcane.iris.pack.PackValidationRegistry;
import art.arcane.iris.pack.PackValidationResult;
import art.arcane.iris.platform.bukkit.plugin.VolmitPlugin;
import org.junit.After;
import org.junit.Rule;
import org.junit.Before;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.generator.WorldInfo;
import org.mockito.MockedStatic;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.ArrayList;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import art.arcane.iris.testsupport.FakeScheduler;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.any;

public class IrisWorldGeneratorResolverTest {
    @Before
    public void installUnboundNms() {
        UnboundNms.install();
    }

    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void snapshotDeferralRequiresAnUnresolvedBlockWithAPendingProvider() {
        ExternalDataService external = mock(ExternalDataService.class);
        when(external.awaitsBlocksFor(any())).thenCallRealMethod();
        when(external.hasPendingBlockProvider("itemsadder:example/stone")).thenReturn(true);
        PackValidationResult unavailable = new PackValidationResult("pack", List.of("unavailable"), List.of(), 1L,
                List.of(new CompatFinding(CompatRegistry.BLOCK, "itemsadder:example/stone",
                        CompatAction.EXCLUDED, "biome", "main", "layers[0]")), "26.2");

        assertTrue(IrisWorldGeneratorResolver.hasPendingExternalContent(unavailable, external));
        when(external.hasPendingBlockProvider("itemsadder:example/stone")).thenReturn(false);
        assertFalse(IrisWorldGeneratorResolver.hasPendingExternalContent(unavailable, external));
        assertFalse(IrisWorldGeneratorResolver.hasPendingExternalContent(unavailable, null));
        assertFalse(IrisWorldGeneratorResolver.hasPendingExternalContent(
                new PackValidationResult("vanilla", List.of(), List.of(), 1L), external));
    }

    @After
    public void clearValidationState() {
        PackValidationRegistry.clear();
        IrisStartupValidation.disable();
        WorldLifecycleStaging.clearAll("world_nether");
    }

    @Test
    public void snapshotValidationIsLazyAndExactRootScoped() throws Exception {
        File packRoot = temporaryFolder.newFolder("world", "iris", "pack");
        writeValidPack(packRoot.toPath());
        PackValidationResult unrelatedNamedFailure = new PackValidationResult(
                "pack", List.of("unrelated basename failure"), List.of(), 1L);
        PackValidationRegistry.publish(unrelatedNamedFailure);

        PackValidationResult result = IrisWorldGeneratorResolver.requireSnapshotLoadable(packRoot);

        assertTrue(result.isLoadable());
        assertEquals(result, PackValidationRegistry.get(packRoot.toPath()));
        assertEquals(unrelatedNamedFailure, PackValidationRegistry.get("pack"));
    }

    @Test
    public void invalidatedSnapshotIsValidatedAgainBeforeAuthorization() throws Exception {
        File packRoot = temporaryFolder.newFolder("replace", "iris", "pack");
        writeValidPack(packRoot.toPath());
        assertTrue(IrisWorldGeneratorResolver.requireSnapshotLoadable(packRoot).isLoadable());

        Files.writeString(
                packRoot.toPath().resolve("dimensions/main.json"),
                "{",
                StandardCharsets.UTF_8);
        PackValidationRegistry.remove(packRoot.toPath());

        assertThrows(BrokenPackException.class,
                () -> IrisWorldGeneratorResolver.requireSnapshotLoadable(packRoot));
        PackValidationResult invalid = PackValidationRegistry.get(packRoot.toPath());
        assertNotNull(invalid);
        assertFalse(invalid.getBlockingErrors().toString(), invalid.isLoadable());
    }

    @Test
    public void providerEventsCoalesceAndRefreshAgainAfterAnInFlightChange() {
        List<Runnable> tasks = new ArrayList<>();
        FakeScheduler scheduler = new FakeScheduler().runAsyncOn(tasks::add);
        IrisWorldGeneratorResolver resolver = spy(new IrisWorldGeneratorResolver(
                mock(VolmitPlugin.class), scheduler, IrisSettings::new, IrisPlatforms.live(),
                    PackValidation.LIVE, () -> null));
        AtomicInteger passes = new AtomicInteger();
        doAnswer(invocation -> {
            if (passes.incrementAndGet() == 1) {
                resolver.requestExternalContentRefresh();
                assertTrue(tasks.isEmpty());
            }
            return null;
        }).when(resolver).refreshExternalContent();
        resolver.requestExternalContentRefresh();
        resolver.requestExternalContentRefresh();
        assertEquals(1, tasks.size());
        tasks.removeFirst().run();
        assertEquals(1, passes.get());
        assertEquals(1, tasks.size());
        tasks.removeFirst().run();
        assertEquals(2, passes.get());
        assertTrue(tasks.isEmpty());
    }

    @Test
    public void paperStartupAliasResolvesToCanonicalRuntimeKey() throws Exception {
        File levelRoot = ownedLevelRoot("startup-alias", "moon");

        assertEquals(
                new NamespacedKey("iris", "moon"),
                IrisWorldGeneratorResolver.configuredWorldKey("world_iris_moon", "world", levelRoot)
        );
        assertEquals(
                new NamespacedKey("iris", "moon"),
                IrisWorldGeneratorResolver.configuredWorldKey("moon", "world", levelRoot)
        );
        assertEquals(
                NamespacedKey.minecraft("overworld"),
                IrisWorldGeneratorResolver.configuredWorldKey("world", "world", levelRoot)
        );
    }

    @Test
    public void multiverseRuntimeKeyedNameResolvesToTheStoredIrisWorld() throws Exception {
        File levelRoot = ownedLevelRoot("runtime-keyed", "moon");

        assertEquals(
                "mv load names an Iris world iris_<key> because its keyed creator refuses the namespace",
                new NamespacedKey("iris", "moon"),
                IrisWorldGeneratorResolver.configuredWorldKey("iris_moon", "world", levelRoot)
        );
    }

    @Test
    public void runtimeKeyedNameWithoutStorageKeepsItsLiteralKey() throws Exception {
        File levelRoot = ownedLevelRoot("runtime-keyed-missing", "elsewhere");

        assertEquals(
                new NamespacedKey("iris", "iris_moon"),
                IrisWorldGeneratorResolver.configuredWorldKey("iris_moon", "world", levelRoot)
        );
    }

    @Test
    public void literalWorldStorageWinsOverTheRuntimeKeyedReading() throws Exception {
        File levelRoot = ownedLevelRoot("runtime-keyed-collision", "moon");
        assertTrue(new File(levelRoot, "dimensions/iris/iris_moon").mkdirs());

        assertEquals(
                "a world genuinely created as iris_moon keeps its own identity",
                new NamespacedKey("iris", "iris_moon"),
                IrisWorldGeneratorResolver.configuredWorldKey("iris_moon", "world", levelRoot)
        );
    }

    @Test
    public void levelNamedIrisStillResolvesItsOwnStartupNames() throws Exception {
        File levelRoot = temporaryFolder.newFolder("level-named-iris", "iris");
        assertTrue(new File(levelRoot, "dimensions/iris/moon").mkdirs());

        assertEquals(
                new NamespacedKey("iris", "moon"),
                IrisWorldGeneratorResolver.configuredWorldKey("iris_iris_moon", "iris", levelRoot)
        );
    }

    /**
     * A refusal has to name the world the admin typed. The generation guard keeps the storage-existence
     * check that stops a genuine iris_moon world being mis-mapped; the message must not, or an orphan is
     * described as iris:iris_orphan1 and the remedy names a world that never existed.
     */
    @Test
    public void refusalMessagesNameTheRuntimeKeyedWorldWithoutItsStorage() {
        assertEquals(
                new NamespacedKey("iris", "orphan1"),
                IrisWorldGeneratorResolver.messageWorldKey("iris_orphan1", "world")
        );
        assertEquals(
                new NamespacedKey("iris", "moon"),
                IrisWorldGeneratorResolver.messageWorldKey("world_iris_moon", "world")
        );
        assertEquals(
                "a world genuinely created as iris_moon keeps its own identity",
                new NamespacedKey("iris", "iris_moon"),
                IrisWorldGeneratorResolver.messageWorldKey("world_iris_iris_moon", "world")
        );
        assertEquals(
                NamespacedKey.minecraft("overworld"),
                IrisWorldGeneratorResolver.messageWorldKey("world", "world")
        );
    }

    private File ownedLevelRoot(String scope, String worldKey) throws Exception {
        File levelRoot = temporaryFolder.newFolder(scope, "world");
        assertTrue(new File(levelRoot, "dimensions/iris/" + worldKey).mkdirs());
        return levelRoot;
    }

    @Test
    public void plotSquaredDiscoveryProbeIsIgnoredQuietly() {
        try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class);
             MockedStatic<Iris> _ = mockStatic(Iris.class)) {
            bukkit.when(() -> Bukkit.getWorld("CheckingPlotSquaredGenerator")).thenReturn(null);

            ChunkGenerator probe = new IrisWorldGeneratorResolver(null, new FakeScheduler(), IrisSettings::new, IrisPlatforms.live(),
                    PackValidation.LIVE, () -> null)
                    .resolveDefaultWorldGenerator("CheckingPlotSquaredGenerator", "");

            assertNull("Iris cannot be used as a PlotSquared base generator", probe);
            bukkit.verify(Bukkit::shutdown, never());
        }
    }

    @Test
    public void plotSquaredSentinelWithDimensionIdUsesNormalOwnershipChecks() throws Exception {
        File worldContainer = temporaryFolder.newFolder("plotsquared-non-probe");
        File levelRoot = new File(worldContainer, "world");
        assertTrue(levelRoot.mkdirs());

        try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class);
             MockedStatic<Iris> _ = mockStatic(Iris.class)) {
            mockServer(bukkit, worldContainer, levelRoot, List.of());

            String refusal = assertFailsClosed(() -> new IrisWorldGeneratorResolver(null, new FakeScheduler(), IrisSettings::new, IrisPlatforms.live(),
                    PackValidation.LIVE, () -> null)
                    .resolveDefaultWorldGenerator("CheckingPlotSquaredGenerator", "overworld"));

            assertTrue(refusal, refusal.contains("CheckingPlotSquaredGenerator"));
            bukkit.verify(Bukkit::shutdown, never());
        }
    }

    @Test
    public void discoveryProbeOfLoadedWorldReturnsInertGeneratorQuietly() {
        try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class);
             MockedStatic<Iris> _ = mockStatic(Iris.class)) {
            bukkit.when(() -> Bukkit.getWorld("world")).thenReturn(mock(World.class));
            IrisStartupValidation.begin();
            IrisStartupValidation.requireRestart("restart boundary");

            ChunkGenerator probe = new IrisWorldGeneratorResolver(null, new FakeScheduler(), IrisSettings::new, IrisPlatforms.live(),
                    PackValidation.LIVE, () -> null)
                    .resolveDefaultWorldGenerator("world", "");

            assertNotNull("Multiverse drops Iris from /mv generators when the probe returns null", probe);
            bukkit.verify(Bukkit::shutdown, never());
            IllegalStateException refusal = assertThrows(
                    IllegalStateException.class,
                    () -> probe.generateNoise(mock(WorldInfo.class), new Random(), 0, 0, null));
            assertTrue(refusal.getMessage(), refusal.getMessage().contains("'world'"));
            assertTrue(refusal.getMessage(), refusal.getMessage().contains("discovery probe"));
        }
    }

    // Checks that the deprecated legacy bedrock hook stays closed.
    @SuppressWarnings("deprecation")
    @Test
    public void restartRequiredDefaultWorldCannotFallBackToVanilla() {
        ChunkGenerator stagedGenerator = mock(ChunkGenerator.class);
        ChunkGenerator vanillaFallback = mock(ChunkGenerator.class);
        WorldLifecycleStaging.stageGenerator("world_nether", stagedGenerator, null);
        IrisStartupValidation.begin();
        IrisStartupValidation.requireRestart("updated external datapacks require restart");

        try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class);
             MockedStatic<Iris> _ = mockStatic(Iris.class)) {
            bukkit.when(() -> Bukkit.getWorld("world_nether")).thenReturn(null);

            ChunkGenerator selected = craftBukkitGeneratorOrFallback(
                    () -> new IrisWorldGeneratorResolver(null, new FakeScheduler(), IrisSettings::new, IrisPlatforms.live(),
                    PackValidation.LIVE, () -> null)
                            .resolveDefaultWorldGenerator("world_nether", "underworld"),
                    vanillaFallback
            );

            assertNotSame(vanillaFallback, selected);
            assertNotSame(stagedGenerator, selected);
            assertSame(stagedGenerator, WorldLifecycleStaging.consumeGenerator("world_nether"));
            WorldInfo worldInfo = mock(WorldInfo.class);
            Random random = new Random();
            assertFalse(selected.shouldGenerateNoise());
            assertFalse(selected.shouldGenerateNoise(worldInfo, random, 0, 0));
            assertFalse(selected.shouldGenerateSurface());
            assertFalse(selected.shouldGenerateSurface(worldInfo, random, 0, 0));
            assertFalse(selected.shouldGenerateBedrock());
            assertFalse(selected.shouldGenerateCaves());
            assertFalse(selected.shouldGenerateCaves(worldInfo, random, 0, 0));
            assertFalse(selected.shouldGenerateDecorations());
            assertFalse(selected.shouldGenerateDecorations(worldInfo, random, 0, 0));
            assertFalse(selected.shouldGenerateMobs());
            assertFalse(selected.shouldGenerateMobs(worldInfo, random, 0, 0));
            assertFalse(selected.shouldGenerateStructures());
            assertFalse(selected.shouldGenerateStructures(worldInfo, random, 0, 0));
            IllegalStateException refusal = assertThrows(
                    IllegalStateException.class,
                    () -> selected.generateNoise(
                            worldInfo,
                            random,
                            0,
                            0,
                            mock(ChunkGenerator.ChunkData.class)
                    )
            );
            assertTrue(refusal.getMessage(), refusal.getMessage().contains("world_nether"));
            assertTrue(refusal.getMessage(), refusal.getMessage().contains("updated external datapacks require restart"));
        }
    }

    @Test
    public void everyBlockingStartupStateReturnsFailClosedGenerator() {
        try (MockedStatic<Bukkit> _ = mockStatic(Bukkit.class);
             MockedStatic<Iris> _ = mockStatic(Iris.class)) {
            IrisStartupValidation.begin();
            assertStartupStateFailsClosed("world_pending", "external datapacks");

            IrisStartupValidation.begin();
            IrisStartupValidation.markDatapacksInvalid("invalid external datapack state");
            assertStartupStateFailsClosed("world_datapack_invalid", "invalid external datapack state");

            IrisStartupValidation.begin();
            IrisStartupValidation.markDatapacksReady();
            IrisStartupValidation.markPacksInvalid(List.of("invalid dimension pack state"));
            assertStartupStateFailsClosed("world_pack_invalid", "invalid dimension pack state");
        }
    }

    @Test
    public void readyStartupStillConsumesStagedGenerator() {
        ChunkGenerator stagedGenerator = mock(ChunkGenerator.class);
        WorldLifecycleStaging.stageGenerator("world_nether", stagedGenerator, null);
        IrisStartupValidation.begin();
        IrisStartupValidation.markDatapacksReady();
        IrisStartupValidation.markPacksReady();

        try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class);
             MockedStatic<Iris> _ = mockStatic(Iris.class)) {
            bukkit.when(() -> Bukkit.getWorld("world_nether")).thenReturn(null);

            ChunkGenerator selected = new IrisWorldGeneratorResolver(null, new FakeScheduler(), IrisSettings::new, IrisPlatforms.live(),
                    PackValidation.LIVE, () -> null)
                    .resolveDefaultWorldGenerator("world_nether", "underworld");

            assertSame(stagedGenerator, selected);
        }
    }

    @Test
    public void externalCreateWithoutIrisStorageFailsClosedWithoutShutdown() throws Exception {
        File worldContainer = temporaryFolder.newFolder("external-create");
        File levelRoot = new File(worldContainer, "world");
        assertTrue(levelRoot.mkdirs());

        try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class);
             MockedStatic<Iris> _ = mockStatic(Iris.class)) {
            mockServer(bukkit, worldContainer, levelRoot, List.of());

            String refusal = assertFailsClosed(() -> new IrisWorldGeneratorResolver(null, new FakeScheduler(), IrisSettings::new, IrisPlatforms.live(),
                    PackValidation.LIVE, () -> null)
                    .resolveDefaultWorldGenerator("mvtest", "overworld"));

            assertTrue(refusal, refusal.contains("mvtest"));
            assertTrue(refusal, refusal.contains("/iris create"));
            bukkit.verify(Bukkit::shutdown, never());
        }
    }

    @Test
    public void ownedIrisWorldWithUnusableSnapshotFailsClosedWithoutShutdown() throws Exception {
        File worldContainer = temporaryFolder.newFolder("owned-broken");
        File levelRoot = new File(worldContainer, "world");
        assertTrue(levelRoot.mkdirs());
        assertTrue(new File(worldContainer, "world_iris_moon/dimensions/iris/moon").mkdirs());

        try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class);
             MockedStatic<Iris> _ = mockStatic(Iris.class)) {
            mockServer(bukkit, worldContainer, levelRoot, List.of());

            String refusal = assertFailsClosed(() -> new IrisWorldGeneratorResolver(null, new FakeScheduler(), IrisSettings::new, IrisPlatforms.live(),
                    PackValidation.LIVE, () -> null)
                    .resolveDefaultWorldGenerator("world_iris_moon", "overworld"));

            assertTrue(refusal, refusal.contains("world_iris_moon"));
            bukkit.verify(Bukkit::shutdown, never());
        }
    }

    /**
     * The tester's failure: a world whose generation history no longer matches the live registries. CraftServer
     * turns a throw here into the vanilla generator, so the history failure has to come back as a generator that
     * refuses to create the level.
     */
    @Test
    public void unusableGenerationHistoryFailsClosedWithoutShutdown() throws Exception {
        File worldContainer = temporaryFolder.newFolder("history-broken").getCanonicalFile();
        File levelRoot = new File(worldContainer, "world");
        File dimensionRoot = new File(levelRoot, "dimensions/iris/moon");
        assertTrue(new File(dimensionRoot, "iris/generation").mkdirs());

        try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class);
             MockedStatic<Iris> _ = mockStatic(Iris.class);
             MockedStatic<IrisWorlds> worlds = mockStatic(IrisWorlds.class)) {
            mockServer(bukkit, worldContainer, levelRoot, List.of());
            worlds.when(() -> IrisWorlds.readBukkitWorldSeed("moon")).thenReturn(1337L);

            String refusal = assertFailsClosed(() -> new IrisWorldGeneratorResolver(null, new FakeScheduler(), IrisSettings::new, IrisPlatforms.live(),
                    PackValidation.LIVE, () -> null)
                    .resolveDefaultWorldGenerator("moon", "overworld"));

            assertTrue(refusal, refusal.contains("'moon'"));
            assertTrue(refusal, refusal.contains("generation history is unusable"));
            bukkit.verify(Bukkit::shutdown, never());
        }
    }

    @Test
    public void internalLoadsGetTheResolutionFailureWithoutShutdown() throws Exception {
        File worldContainer = temporaryFolder.newFolder("internal-load").getCanonicalFile();
        File levelRoot = new File(worldContainer, "world");
        File dimensionRoot = new File(levelRoot, "dimensions/iris/moon");
        assertTrue(new File(dimensionRoot, "iris/generation").mkdirs());

        try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class);
             MockedStatic<Iris> iris = mockStatic(Iris.class);
             MockedStatic<IrisWorlds> worlds = mockStatic(IrisWorlds.class)) {
            mockServer(bukkit, worldContainer, levelRoot, List.of());
            worlds.when(() -> IrisWorlds.readBukkitWorldSeed("moon")).thenReturn(1337L);

            IllegalStateException failure = assertThrows(
                    IllegalStateException.class,
                    () -> new IrisWorldGeneratorResolver(null, new FakeScheduler(), IrisSettings::new, IrisPlatforms.live(),
                    PackValidation.LIVE, () -> null).requireWorldGenerator("moon", "overworld"));

            assertTrue(failure.getMessage(), failure.getMessage().contains("generation history is unusable"));
            bukkit.verify(Bukkit::shutdown, never());
            iris.verify(() -> Iris.error(any(String.class), any(Object[].class)), never());
        }
    }

    /**
     * A vanilla slot bound to Iris in bukkit.yml with no Iris storage stops startup, so no command can run until the
     * binding is gone. /iris create is for new worlds anyway; a vanilla slot is taken over with /iris replace.
     */
    @Test
    public void vanillaDimensionSlotWithoutFrozenPackFailsClosed() throws Exception {
        File worldContainer = temporaryFolder.newFolder("vanilla-slot");
        File levelRoot = new File(worldContainer, "world");
        assertTrue(new File(levelRoot, "dimensions/minecraft/the_nether").mkdirs());

        try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class);
             MockedStatic<Iris> _ = mockStatic(Iris.class)) {
            mockServer(bukkit, worldContainer, levelRoot, List.of());

            String refusal = assertFailsClosed(() -> new IrisWorldGeneratorResolver(null, new FakeScheduler(), IrisSettings::new, IrisPlatforms.live(),
                    PackValidation.LIVE, () -> null)
                    .resolveDefaultWorldGenerator("world_nether", "overworld"));

            assertTrue(refusal, refusal.contains("minecraft:the_nether"));
            assertTrue(refusal, refusal.contains("worlds.world_nether.generator"));
            assertTrue(refusal, refusal.contains("bukkit.yml"));
            assertTrue(refusal, refusal.contains("/iris replace minecraft:the_nether type=<pack>"));
            assertFalse(refusal, refusal.contains("/iris create"));
            bukkit.verify(Bukkit::shutdown, never());
        }
    }

    /**
     * The fix for a vanilla slot bound to Iris is removing the binding. Given for an Iris world whose history is
     * gone, that fix loads the world under the vanilla generator, which writes vanilla terrain into it.
     */
    @Test
    public void vanillaSlotHoldingAnIrisWorldKeepsItsBindingAndPointsAtTheHistory() throws Exception {
        File worldContainer = temporaryFolder.newFolder("iris-in-vanilla-slot");
        File levelRoot = new File(worldContainer, "world");
        File dimensionRoot = new File(levelRoot, "dimensions/minecraft/overworld");
        assertTrue(new File(dimensionRoot, "iris/engine-data").mkdirs());
        assertTrue(new File(dimensionRoot, "data/minecraft").mkdirs());
        assertTrue(new File(dimensionRoot, "data/minecraft/world_gen_settings.dat").createNewFile());

        try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class);
             MockedStatic<Iris> _ = mockStatic(Iris.class)) {
            mockServer(bukkit, worldContainer, levelRoot, List.of());

            String refusal = assertFailsClosed(() -> new IrisWorldGeneratorResolver(null, new FakeScheduler(), IrisSettings::new, IrisPlatforms.live(),
                    PackValidation.LIVE, () -> null)
                    .resolveDefaultWorldGenerator("world", "overworld"));

            assertTrue(refusal, refusal.contains("minecraft:overworld"));
            assertTrue(refusal, refusal.contains("is an Iris world"));
            assertTrue(refusal, refusal.contains(new File(dimensionRoot, "iris/generation").getPath()));
            assertFalse(refusal, refusal.contains("Remove worlds.world.generator"));
            assertFalse(refusal, refusal.contains("/iris replace"));
        }
    }

    /**
     * A start refused before the overworld existed still leaves level.dat behind, and vanilla cannot start from a
     * level.dat that has no world generation settings next to it.
     */
    @Test
    public void vanillaSlotRefusalOnANeverCreatedLevelNamesTheLeftoverLevelDat() throws Exception {
        File worldContainer = temporaryFolder.newFolder("never-created");
        File levelRoot = new File(worldContainer, "world");
        assertTrue(levelRoot.mkdirs());

        try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class);
             MockedStatic<Iris> _ = mockStatic(Iris.class)) {
            mockServer(bukkit, worldContainer, levelRoot, List.of());

            String refusal = assertFailsClosed(() -> new IrisWorldGeneratorResolver(null, new FakeScheduler(), IrisSettings::new, IrisPlatforms.live(),
                    PackValidation.LIVE, () -> null)
                    .resolveDefaultWorldGenerator("world", "overworld"));

            assertTrue(refusal, refusal.contains("Remove worlds.world.generator"));
            assertTrue(refusal, refusal.contains(new File(levelRoot, "level.dat").getPath()));
        }
    }

    @Test
    public void vanillaSlotRefusalOnAnExistingLevelLeavesLevelDatAlone() throws Exception {
        File worldContainer = temporaryFolder.newFolder("existing-vanilla");
        File levelRoot = new File(worldContainer, "world");
        File settings = new File(levelRoot, "dimensions/minecraft/overworld/data/minecraft/world_gen_settings.dat");
        assertTrue(settings.getParentFile().mkdirs());
        assertTrue(settings.createNewFile());

        try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class);
             MockedStatic<Iris> _ = mockStatic(Iris.class)) {
            mockServer(bukkit, worldContainer, levelRoot, List.of());

            String refusal = assertFailsClosed(() -> new IrisWorldGeneratorResolver(null, new FakeScheduler(), IrisSettings::new, IrisPlatforms.live(),
                    PackValidation.LIVE, () -> null)
                    .resolveDefaultWorldGenerator("world", "overworld"));

            assertTrue(refusal, refusal.contains("Remove worlds.world.generator"));
            assertFalse(refusal, refusal.contains("level.dat"));
        }
    }

    @Test
    public void alreadyLoadedIrisKeyIsRefusedBeforeAnyEngineCanStart() throws Exception {
        File worldContainer = temporaryFolder.newFolder("duplicate-key");
        File levelRoot = new File(worldContainer, "world");
        assertTrue(levelRoot.mkdirs());
        writeValidPack(new File(levelRoot, "dimensions/iris/irisworld/iris/pack").toPath());

        World loaded = mock(World.class);
        when(loaded.getKey()).thenReturn(new NamespacedKey("iris", "irisworld"));
        when(loaded.getName()).thenReturn("world_iris_irisworld");

        try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class);
             MockedStatic<Iris> _ = mockStatic(Iris.class)) {
            mockServer(bukkit, worldContainer, levelRoot, List.of(loaded));

            String refusal = assertFailsClosed(() -> new IrisWorldGeneratorResolver(null, new FakeScheduler(), IrisSettings::new, IrisPlatforms.live(),
                    PackValidation.LIVE, () -> null)
                    .resolveDefaultWorldGenerator("irisworld", "overworld"));

            assertTrue(refusal, refusal.contains("iris:irisworld"));
            assertTrue(refusal, refusal.contains("world_iris_irisworld"));
            bukkit.verify(Bukkit::shutdown, never());
        }
    }

    private static void mockServer(MockedStatic<Bukkit> bukkit, File worldContainer, File levelRoot, List<World> worlds) {
        Server server = mock(Server.class);
        when(server.getLevelDirectory()).thenReturn(levelRoot.toPath());
        bukkit.when(Bukkit::getServer).thenReturn(server);
        bukkit.when(Bukkit::getWorldContainer).thenReturn(worldContainer);
        bukkit.when(Bukkit::getWorlds).thenReturn(worlds);
    }

    /**
     * Resolves through CraftServer's fallback and proves the result is Iris' refusal rather than vanilla: Paper
     * calls getDefaultBiomeProvider before the level exists, and that throw is what stops the level being created.
     */
    private static String assertFailsClosed(Supplier<ChunkGenerator> resolution) {
        ChunkGenerator vanillaFallback = mock(ChunkGenerator.class);
        ChunkGenerator selected = craftBukkitGeneratorOrFallback(resolution, vanillaFallback);
        assertNotSame(vanillaFallback, selected);
        IllegalStateException refusal = assertThrows(
                IllegalStateException.class,
                () -> selected.getDefaultBiomeProvider(mock(WorldInfo.class)));
        return refusal.getMessage();
    }

    private static void writeValidPack(Path packRoot) throws Exception {
        Files.createDirectories(packRoot.resolve("dimensions"));
        Files.createDirectories(packRoot.resolve("regions"));
        Files.createDirectories(packRoot.resolve("biomes"));
        Files.writeString(
                packRoot.resolve("dimensions/main.json"),
                "{\"regions\":[\"region\"]}",
                StandardCharsets.UTF_8);
        Files.writeString(
                packRoot.resolve("regions/region.json"),
                "{\"landBiomes\":[\"biome\"]}",
                StandardCharsets.UTF_8);
        Files.writeString(
                packRoot.resolve("biomes/biome.json"),
                "{\"name\":\"Biome\"}",
                StandardCharsets.UTF_8);
    }

    private static void assertStartupStateFailsClosed(String worldName, String expectedReason) {
        ChunkGenerator vanillaFallback = mock(ChunkGenerator.class);
        ChunkGenerator selected = craftBukkitGeneratorOrFallback(
                () -> new IrisWorldGeneratorResolver(null, new FakeScheduler(), IrisSettings::new, IrisPlatforms.live(),
                    PackValidation.LIVE, () -> null)
                        .resolveDefaultWorldGenerator(worldName, "overworld"),
                vanillaFallback
        );
        assertNotSame(vanillaFallback, selected);
        IllegalStateException refusal = assertThrows(
                IllegalStateException.class,
                () -> selected.generateNoise(
                        mock(WorldInfo.class),
                        new Random(),
                        0,
                        0,
                        mock(ChunkGenerator.ChunkData.class)
                )
        );
        assertTrue(refusal.getMessage(), refusal.getMessage().contains(worldName));
        assertTrue(refusal.getMessage(), refusal.getMessage().contains(expectedReason));
    }

    private static ChunkGenerator craftBukkitGeneratorOrFallback(
            Supplier<ChunkGenerator> resolution,
            ChunkGenerator fallback
    ) {
        try {
            ChunkGenerator selected = resolution.get();
            return selected == null ? fallback : selected;
        } catch (Throwable ignoredGeneratorFailure) {
            return fallback;
        }
    }
}
