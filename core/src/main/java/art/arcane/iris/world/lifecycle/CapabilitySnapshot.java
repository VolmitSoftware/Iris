package art.arcane.iris.world.lifecycle;

import art.arcane.iris.spi.CapabilityProbe;
import art.arcane.iris.world.task.J;
import art.arcane.volmlib.util.scheduling.FoliaScheduler;
import org.bukkit.Bukkit;
import art.arcane.volmlib.nativelib.NativeAdapters;
import art.arcane.volmlib.nativelib.server.NativeServerDiagnostics;
import art.arcane.volmlib.nativelib.terrain.NativeWorldRuntime;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.ServicesManager;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;

public final class CapabilitySnapshot {
    static final String WORLDS_PROVIDER_CLASS = "net.thenextlvl.worlds.api.WorldsProvider";
    private static final String LEVEL_STEM_CLASS = "net.thenextlvl.worlds.api.generator.LevelStem";
    private static final String GENERATOR_TYPE_CLASS = "net.thenextlvl.worlds.api.generator.GeneratorType";

    private final ServerFamily serverFamily;
    private final boolean regionizedRuntime;
    private final Object worldsProvider;
    private final Class<?> worldsLevelStemClass;
    private final Class<?> worldsGeneratorTypeClass;
    private final String worldsProviderResolution;
    private final NativeWorldRuntime nativeRuntime;
    private final Method chunkAtAsyncMethod;

    CapabilitySnapshot(
            ServerFamily serverFamily,
            boolean regionizedRuntime,
            Object worldsProvider,
            Class<?> worldsLevelStemClass,
            Class<?> worldsGeneratorTypeClass,
            String worldsProviderResolution,
            NativeWorldRuntime nativeRuntime,
            Method chunkAtAsyncMethod
    ) {
        this.serverFamily = serverFamily;
        this.regionizedRuntime = regionizedRuntime;
        this.worldsProvider = worldsProvider;
        this.worldsLevelStemClass = worldsLevelStemClass;
        this.worldsGeneratorTypeClass = worldsGeneratorTypeClass;
        this.worldsProviderResolution = worldsProviderResolution;
        this.nativeRuntime = nativeRuntime;
        this.chunkAtAsyncMethod = chunkAtAsyncMethod;
    }

    public static CapabilitySnapshot probe() {
        Server server = Bukkit.getServer();
        boolean regionizedRuntime = FoliaScheduler.isRegionizedRuntime(server);
        ServerFamily serverFamily = detectServerFamily(server, regionizedRuntime);

        WorldsProviderLookup worlds;
        try {
            worlds = resolveWorldsProvider(Bukkit.getServicesManager(), CapabilitySnapshot.class.getClassLoader());
        } catch (Throwable e) {
            worlds = WorldsProviderLookup.inactive(e.getClass().getSimpleName() + ": " + e.getMessage());
        }

        NativeWorldRuntime nativeRuntime = NativeAdapters.find(NativeWorldRuntime.class).orElse(null);
        Method chunkAtAsyncMethod = CapabilityProbe.attempt("world#getChunkAtAsync", CapabilitySnapshot::resolveChunkAtAsync, null);

        return new CapabilitySnapshot(
                serverFamily,
                regionizedRuntime,
                worlds.provider(),
                worlds.levelStemClass(),
                worlds.generatorTypeClass(),
                worlds.resolution(),
                nativeRuntime,
                chunkAtAsyncMethod
        );
    }

    public ServerFamily serverFamily() {
        return serverFamily;
    }

    public boolean regionizedRuntime() {
        return regionizedRuntime;
    }

    public Object worldsProvider() {
        return worldsProvider;
    }

    public Class<?> worldsLevelStemClass() {
        return worldsLevelStemClass;
    }

    public Class<?> worldsGeneratorTypeClass() {
        return worldsGeneratorTypeClass;
    }

    public Method chunkAtAsyncMethod() {
        return chunkAtAsyncMethod;
    }

    public NativeWorldRuntime nativeRuntime() {
        return nativeRuntime;
    }

    public boolean hasWorldsProvider() {
        return worldsProvider != null && worldsLevelStemClass != null && worldsGeneratorTypeClass != null;
    }

    public boolean hasPaperLikeRuntime() {
        return nativeRuntime != null && nativeRuntime.available();
    }

    public String worldsProviderResolution() {
        return worldsProviderResolution;
    }

    public String paperLikeResolution() {
        return nativeRuntime == null ? "unsupported" : nativeRuntime.description();
    }

    public String describe() {
        return "family=" + serverFamily.id()
                + ", regionizedRuntime=" + regionizedRuntime
                + ", worldsProvider=" + worldsProviderResolution
                + ", paperLike=" + paperLikeResolution()
                + ", serverRegistryAccess=" + (nativeRuntime != null && nativeRuntime.supportsRegistryAccess())
                + ", unloadAsync=" + (nativeRuntime != null && nativeRuntime.supportsUnloadAsync())
                + ", chunkAsync=" + (chunkAtAsyncMethod != null);
    }

    static ServerFamily detectServerFamily(Server server, boolean regionizedRuntime) {
        boolean foliaScheduler = regionizedRuntime || J.isFolia();
        boolean canvasRuntime = hasCanvasRuntime(NativeAdapters.find(NativeServerDiagnostics.class));
        if (server == null) {
            return detectServerFamily("", "", "", canvasRuntime, foliaScheduler);
        }
        return detectServerFamily(server.getName(), server.getVersion(), server.getClass().getName(), canvasRuntime, foliaScheduler);
    }

    /** Branding wins over runtime hints, checked from the most specific fork down; the scheduler only decides when nothing is branded. */
    static ServerFamily detectServerFamily(String name, String version, String className, boolean canvasRuntime, boolean foliaScheduler) {
        if (mentions(name, version, className, "folia")) {
            return ServerFamily.FOLIA;
        }
        if (canvasRuntime || mentions(name, version, className, "canvas")) {
            return ServerFamily.CANVAS;
        }
        if (mentions(name, version, className, "purpur")) {
            return ServerFamily.PURPUR;
        }
        if (mentions(name, version, className, "paper") || mentions(name, version, className, "pufferfish")) {
            return ServerFamily.PAPER;
        }
        if (mentions(name, version, className, "spigot")) {
            return ServerFamily.SPIGOT;
        }
        if (mentions(name, version, className, "craftbukkit") || mentions(name, version, "", "bukkit")) {
            return ServerFamily.BUKKIT;
        }
        return foliaScheduler ? ServerFamily.FOLIA : ServerFamily.UNKNOWN;
    }

    private static boolean mentions(String name, String version, String className, String lowerCaseMarker) {
        return containsIgnoreCase(name, lowerCaseMarker)
                || containsIgnoreCase(version, lowerCaseMarker)
                || containsIgnoreCase(className, lowerCaseMarker);
    }

    static boolean hasCanvasRuntime(Optional<NativeServerDiagnostics> diagnostics) {
        return diagnostics.map(found -> found.isCanvas(CapabilitySnapshot.class.getClassLoader())).orElse(false);
    }

    private static boolean containsIgnoreCase(String value, String lowerCaseMarker) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(lowerCaseMarker);
    }

    static Method resolveChunkAtAsync() throws NoSuchMethodException {
        return CapabilityResolution.resolveMethod(World.class, "getChunkAtAsync", CapabilitySnapshot::takesChunkCoordinatesAndGenerateFlag);
    }

    static boolean takesChunkCoordinatesAndGenerateFlag(Method method) {
        return Arrays.equals(method.getParameterTypes(), new Class<?>[]{int.class, int.class, boolean.class});
    }

    record WorldsProviderLookup(Object provider, Class<?> levelStemClass, Class<?> generatorTypeClass, String resolution) {
        static WorldsProviderLookup inactive(String resolution) {
            return new WorldsProviderLookup(null, null, null, resolution);
        }
    }

    /**
     * Asks the services manager directly first. When Iris cannot see the Worlds API classes, scans the registered
     * services for the provider and loads the API classes through the provider's own class loader instead.
     */
    static WorldsProviderLookup resolveWorldsProvider(ServicesManager services, ClassLoader pluginLoader) throws ClassNotFoundException {
        WorldsProviderLookup direct = CapabilityProbe.attempt(WORLDS_PROVIDER_CLASS,
                () -> loadWorldsProvider(services, pluginLoader), null);
        if (direct != null && direct.provider() != null) {
            return direct;
        }

        for (Class<?> serviceClass : services.getKnownServices()) {
            if (!WORLDS_PROVIDER_CLASS.equals(serviceClass.getName())) {
                continue;
            }
            RegisteredServiceProvider<?> registration = services.getRegistration(serviceClass);
            if (registration == null) {
                continue;
            }

            Object provider = registration.getProvider();
            ClassLoader loader = serviceClass.getClassLoader();
            return new WorldsProviderLookup(provider,
                    Class.forName(LEVEL_STEM_CLASS, false, loader),
                    Class.forName(GENERATOR_TYPE_CLASS, false, loader),
                    "active(service-scan=" + provider.getClass().getName() + ")");
        }

        return direct != null ? direct : WorldsProviderLookup.inactive("inactive(service scan found nothing)");
    }

    private static WorldsProviderLookup loadWorldsProvider(ServicesManager services, ClassLoader pluginLoader) throws ClassNotFoundException {
        Class<?> worldsProviderClass = Class.forName(WORLDS_PROVIDER_CLASS, true, pluginLoader);
        Class<?> levelStemClass = Class.forName(LEVEL_STEM_CLASS, true, pluginLoader);
        Class<?> generatorTypeClass = Class.forName(GENERATOR_TYPE_CLASS, true, pluginLoader);
        Object provider = services.load(worldsProviderClass);
        String resolution = provider == null ? "inactive(service not registered)" : "active(service=" + provider.getClass().getName() + ")";
        return new WorldsProviderLookup(provider, levelStemClass, generatorTypeClass, resolution);
    }
}
