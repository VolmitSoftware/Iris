package art.arcane.iris.world.lifecycle;

import art.arcane.volmlib.nativelib.terrain.NativeWorldRuntime;
import net.thenextlvl.worlds.api.WorldsProvider;
import net.thenextlvl.worlds.api.generator.GeneratorType;
import net.thenextlvl.worlds.api.generator.LevelStem;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.ServicesManager;
import org.junit.Test;

import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class CapabilitySnapshotTest {
    /** Sees only the JDK, the way Iris's own loader sees an API it does not depend on. */
    private static final ClassLoader BLIND_LOADER = new URLClassLoader(new URL[0], null);

    private static final Map<String, ServerFamily> BRAND_MARKERS = Map.of(
            "Folia", ServerFamily.FOLIA,
            "Canvas", ServerFamily.CANVAS,
            "Purpur", ServerFamily.PURPUR,
            "Paper", ServerFamily.PAPER,
            "Pufferfish", ServerFamily.PAPER,
            "Spigot", ServerFamily.SPIGOT,
            "CraftBukkit", ServerFamily.BUKKIT
    );

    @Test
    public void eachBrandIsRecognisedInTheNameVersionOrServerClass() {
        BRAND_MARKERS.forEach((marker, family) -> {
            assertEquals(marker, family, detect(marker, "", ""));
            assertEquals(marker, family, detect("", "git-" + marker + "-12", ""));
            assertEquals(marker, family, detect("", "", "org." + marker.toLowerCase() + ".Server"));
        });
    }

    @Test
    public void plainBukkitIsRecognisedOnlyFromTheNameOrVersion() {
        assertEquals(ServerFamily.BUKKIT, detect("Bukkit", "", ""));
        assertEquals(ServerFamily.BUKKIT, detect("", "Bukkit 1.21", ""));
        assertEquals(ServerFamily.UNKNOWN, detect("", "", "org.bukkit.Server"));
    }

    @Test
    public void moreSpecificForksWinOverTheProjectsTheyBuildOn() {
        assertEquals(ServerFamily.FOLIA, detect("Folia", "Paper", "Canvas"));
        assertEquals(ServerFamily.CANVAS, detect("Canvas", "Purpur", ""));
        assertEquals(ServerFamily.PURPUR, detect("Purpur", "Paper", ""));
        assertEquals(ServerFamily.PAPER, detect("Paper", "Spigot", "craftbukkit"));
        assertEquals(ServerFamily.SPIGOT, detect("Spigot", "CraftBukkit", ""));
    }

    @Test
    public void canvasRuntimeOutranksEveryBrandButFolia() {
        assertEquals(ServerFamily.CANVAS, CapabilitySnapshot.detectServerFamily("Paper", "", "", true, false));
        assertEquals(ServerFamily.FOLIA, CapabilitySnapshot.detectServerFamily("Folia", "", "", true, false));
    }

    @Test
    public void unbrandedServerFallsBackToItsScheduler() {
        assertEquals(ServerFamily.FOLIA, CapabilitySnapshot.detectServerFamily("Custom", "1.0", "x.Server", false, true));
        assertEquals(ServerFamily.UNKNOWN, CapabilitySnapshot.detectServerFamily("Custom", "1.0", "x.Server", false, false));
        assertEquals(ServerFamily.UNKNOWN, CapabilitySnapshot.detectServerFamily(null, null, null, false, false));
        assertEquals(ServerFamily.PAPER, CapabilitySnapshot.detectServerFamily("Paper", "", "", false, true));
    }

    @Test
    public void liveServerIsReadThroughItsNameAndVersion() {
        org.bukkit.Server server = mock(org.bukkit.Server.class);
        when(server.getName()).thenReturn("Paper");
        when(server.getVersion()).thenReturn("git-Paper-1");

        assertEquals(ServerFamily.PAPER, CapabilitySnapshot.detectServerFamily(server, false));
        assertEquals(ServerFamily.FOLIA, CapabilitySnapshot.detectServerFamily(null, true));
        assertEquals(ServerFamily.UNKNOWN, CapabilitySnapshot.detectServerFamily(null, false));
    }

    @Test
    public void foliaSchedulerMarksAnUnbrandedServerAsFolia() {
        try (org.mockito.MockedStatic<art.arcane.iris.world.task.J> scheduler = org.mockito.Mockito.mockStatic(art.arcane.iris.world.task.J.class)) {
            scheduler.when(art.arcane.iris.world.task.J::isFolia).thenReturn(true);

            assertEquals(ServerFamily.FOLIA, CapabilitySnapshot.detectServerFamily(null, false));
        }
    }

    @Test
    public void canvasRuntimeComesFromTheNativeDiagnostics() {
        art.arcane.volmlib.nativelib.server.NativeServerDiagnostics canvas = mock(art.arcane.volmlib.nativelib.server.NativeServerDiagnostics.class);
        when(canvas.isCanvas(org.mockito.ArgumentMatchers.any())).thenReturn(true);
        art.arcane.volmlib.nativelib.server.NativeServerDiagnostics paper = mock(art.arcane.volmlib.nativelib.server.NativeServerDiagnostics.class);

        assertTrue(CapabilitySnapshot.hasCanvasRuntime(java.util.Optional.of(canvas)));
        assertFalse(CapabilitySnapshot.hasCanvasRuntime(java.util.Optional.of(paper)));
        assertFalse(CapabilitySnapshot.hasCanvasRuntime(java.util.Optional.empty()));
    }

    @Test
    public void chunkAtAsyncResolvesTheIntIntBooleanOverload() throws Exception {
        Method method = CapabilitySnapshot.resolveChunkAtAsync();

        assertEquals("getChunkAtAsync", method.getName());
        assertArrayEquals(new Class<?>[]{int.class, int.class, boolean.class}, method.getParameterTypes());
        assertTrue(CapabilitySnapshot.takesChunkCoordinatesAndGenerateFlag(method));
        assertFalse(CapabilitySnapshot.takesChunkCoordinatesAndGenerateFlag(
                org.bukkit.World.class.getMethod("getChunkAt", int.class, int.class)));
    }

    @Test
    public void visibleWorldsApiIsLoadedThroughTheServicesManager() throws Exception {
        ServicesManager services = mock(ServicesManager.class);
        WorldsProvider provider = mock(WorldsProvider.class);
        when(services.load(WorldsProvider.class)).thenReturn(provider);

        CapabilitySnapshot.WorldsProviderLookup lookup = CapabilitySnapshot.resolveWorldsProvider(services, getClass().getClassLoader());

        assertSame(provider, lookup.provider());
        assertSame(LevelStem.class, lookup.levelStemClass());
        assertSame(GeneratorType.class, lookup.generatorTypeClass());
        assertEquals("active(service=" + provider.getClass().getName() + ")", lookup.resolution());
    }

    @Test
    public void visibleWorldsApiWithoutAProviderIsInactive() throws Exception {
        CapabilitySnapshot.WorldsProviderLookup lookup = CapabilitySnapshot.resolveWorldsProvider(mock(ServicesManager.class),
                getClass().getClassLoader());

        assertNull(lookup.provider());
        assertEquals("inactive(service not registered)", lookup.resolution());
    }

    @Test
    public void registrationAfterTheInitialProbeBecomesVisibleAndCanDisappear() throws Exception {
        ServicesManager services = mock(ServicesManager.class);
        ClassLoader loader = getClass().getClassLoader();
        WorldsProvider provider = mock(WorldsProvider.class);
        when(services.load(WorldsProvider.class)).thenReturn(null, provider, null);
        assertNull(CapabilitySnapshot.resolveWorldsProvider(services, loader).provider());
        assertSame(provider, CapabilitySnapshot.resolveWorldsProvider(services, loader).provider());
        assertNull(CapabilitySnapshot.resolveWorldsProvider(services, loader).provider());
    }

    @Test
    public void hiddenWorldsApiIsFoundByScanningRegisteredServices() throws Exception {
        ServicesManager services = mock(ServicesManager.class);
        WorldsProvider provider = mock(WorldsProvider.class);
        RegisteredServiceProvider<?> registration = mock(RegisteredServiceProvider.class);
        doReturn(provider).when(registration).getProvider();
        doReturn(List.of(String.class, WorldsProvider.class)).when(services).getKnownServices();
        doReturn(registration).when(services).getRegistration(WorldsProvider.class);
        RegisteredServiceProvider<?> unrelated = mock(RegisteredServiceProvider.class);
        doReturn("unrelated").when(unrelated).getProvider();
        doReturn(unrelated).when(services).getRegistration(String.class);

        CapabilitySnapshot.WorldsProviderLookup lookup = CapabilitySnapshot.resolveWorldsProvider(services, BLIND_LOADER);

        assertSame(provider, lookup.provider());
        assertSame(LevelStem.class, lookup.levelStemClass());
        assertSame(GeneratorType.class, lookup.generatorTypeClass());
        assertEquals("active(service-scan=" + provider.getClass().getName() + ")", lookup.resolution());
    }

    @Test
    public void hiddenWorldsApiWithoutARegistrationIsInactive() throws Exception {
        ServicesManager services = mock(ServicesManager.class);
        doReturn(List.of(WorldsProvider.class)).when(services).getKnownServices();

        CapabilitySnapshot.WorldsProviderLookup lookup = CapabilitySnapshot.resolveWorldsProvider(services, BLIND_LOADER);

        assertNull(lookup.provider());
        assertNull(lookup.levelStemClass());
        assertEquals("inactive(service scan found nothing)", lookup.resolution());
    }

    @Test
    public void worldsProviderNeedsAllThreeParts() {
        assertTrue(snapshot(new Object(), Object.class, Object.class, null, null).hasWorldsProvider());
        assertFalse(snapshot(null, Object.class, Object.class, null, null).hasWorldsProvider());
        assertFalse(snapshot(new Object(), null, Object.class, null, null).hasWorldsProvider());
        assertFalse(snapshot(new Object(), Object.class, null, null, null).hasWorldsProvider());
    }

    @Test
    public void accessorsReturnWhatWasProbed() throws Exception {
        Object provider = new Object();
        Method chunkAtAsync = CapabilitySnapshot.resolveChunkAtAsync();
        NativeWorldRuntime runtime = mock(NativeWorldRuntime.class);
        CapabilitySnapshot snapshot = snapshot(provider, LevelStem.class, GeneratorType.class, runtime, chunkAtAsync);

        assertSame(provider, snapshot.worldsProvider());
        assertSame(LevelStem.class, snapshot.worldsLevelStemClass());
        assertSame(GeneratorType.class, snapshot.worldsGeneratorTypeClass());
        assertSame(chunkAtAsync, snapshot.chunkAtAsyncMethod());
        assertSame(runtime, snapshot.nativeRuntime());
        assertEquals("worlds-test", snapshot.worldsProviderResolution());
        assertFalse(snapshot.hasPaperLikeRuntime());
        when(runtime.available()).thenReturn(true);
        assertTrue(snapshot.hasPaperLikeRuntime());
        assertFalse(snapshot(null, null, null, null, null).hasPaperLikeRuntime());
    }

    @Test
    public void describeListsEveryCapability() throws Exception {
        NativeWorldRuntime runtime = mock(NativeWorldRuntime.class);
        when(runtime.description()).thenReturn("available(test)");
        when(runtime.supportsRegistryAccess()).thenReturn(true);
        when(runtime.supportsUnloadAsync()).thenReturn(true);

        String full = snapshot(null, null, null, runtime, CapabilitySnapshot.resolveChunkAtAsync()).describe();
        String bare = snapshot(null, null, null, null, null).describe();

        assertEquals("family=" + ServerFamily.PAPER.id() + ", regionizedRuntime=true, worldsProvider=worlds-test, paperLike=available(test)"
                + ", serverRegistryAccess=true, unloadAsync=true, chunkAsync=true", full);
        assertEquals("family=" + ServerFamily.PAPER.id() + ", regionizedRuntime=true, worldsProvider=worlds-test, paperLike=unsupported"
                + ", serverRegistryAccess=false, unloadAsync=false, chunkAsync=false", bare);
    }

    private static ServerFamily detect(String name, String version, String className) {
        return CapabilitySnapshot.detectServerFamily(name, version, className, false, false);
    }

    private static CapabilitySnapshot snapshot(Object provider, Class<?> levelStem, Class<?> generatorType,
                                               NativeWorldRuntime runtime, Method chunkAtAsync) {
        return new CapabilitySnapshot(ServerFamily.PAPER, true, provider, levelStem, generatorType, "worlds-test", runtime, chunkAtAsync);
    }
}
