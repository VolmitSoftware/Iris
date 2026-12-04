package art.arcane.iris.purity;

import art.arcane.iris.pack.loading.IrisData;
import org.junit.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

import static org.junit.Assert.assertTrue;

/**
 * Keeps Bukkit out of the core packages that no longer need it.
 * <p>
 * A class in a cleaned package may not link to any {@code org.bukkit} type: no class constant, member descriptor or
 * generic signature may name one. Bukkit-only code belongs in {@code adapters/bukkit/plugin}, under the same package
 * name so the shipped jar and its name-based lookups stay as they are. To clean another package, move or rewrite its
 * Bukkit classes and add it to {@link #CLEANED_PACKAGES}; a class that cannot lose Bukkit yet goes into
 * {@link #EXCEPTIONS} with the reason.
 */
public class BukkitFreePackageGateTest {
    private static final String BUKKIT_PACKAGE = "org/bukkit/";

    private static final List<String> CLEANED_PACKAGES = List.of(
            "art/arcane/iris/command/",
            "art/arcane/iris/configuration/",
            "art/arcane/iris/diagnostics/",
            "art/arcane/iris/generation/",
            "art/arcane/iris/localization/",
            "art/arcane/iris/pack/",
            "art/arcane/iris/platform/agent/",
            "art/arcane/iris/platform/bootstrap/",
            "art/arcane/iris/platform/protocol/",
            "art/arcane/iris/platform/reflect/",
            "art/arcane/iris/structure/",
            "art/arcane/iris/studio/map/",
            "art/arcane/iris/studio/render/",
            "art/arcane/iris/studio/tree/",
            "art/arcane/iris/studio/view/",
            "art/arcane/iris/world/history/",
            "art/arcane/iris/world/safeguard/",
            "art/arcane/iris/world/tree/");

    private static final String PACK_TYPE_EDGE =
            "pack type whose Bukkit-typed methods only the Bukkit adapter calls; needs an adapter-side conversion";
    private static final String BUKKIT_BLOCK_EDGE =
            "reads or writes Bukkit block data on the Bukkit placement path";
    private static final String BUKKIT_CHUNK_BUFFER =
            "chunk buffer over the Bukkit ChunkData the Bukkit chunk generator fills";
    private static final String BUKKIT_WORLD_SERVICE =
            "per-world Bukkit service the Bukkit chunk generator starts";
    private static final String BUKKIT_SENDER =
            "commands run for a Bukkit sender until the command system has a platform sender";
    private static final String BUKKIT_SERVER_INSTALL =
            "installs into the Bukkit server's world folder and server configuration";
    private static final String BUKKIT_STRUCTURE_IMPORT =
            "captures structures through the Bukkit structure and world API";
    private static final String RELOCATED_LIBRARY_USER =
            "Bukkit-only, but calls a library that only core's shaded jar relocates; plugin classes are not relocated";
    private static final String BUKKIT_ONLY_PENDING_MOVE =
            "Bukkit-only; moves to the Bukkit plugin once its size and failure-handling limits are met";

    private static final Map<String, String> EXCEPTIONS = Map.ofEntries(
            Map.entry("art/arcane/iris/command/DirectorExecutor", BUKKIT_SENDER),
            Map.entry("art/arcane/iris/command/IrisCommandRegistry", BUKKIT_SENDER),
            Map.entry("art/arcane/iris/generation/biome/IrisBiome", PACK_TYPE_EDGE),
            Map.entry("art/arcane/iris/generation/biome/IrisBiomeCustomParticle", PACK_TYPE_EDGE),
            Map.entry("art/arcane/iris/generation/biome/IrisBiomeCustomSpawn", PACK_TYPE_EDGE),
            Map.entry("art/arcane/iris/generation/biome/IrisBiomeDerivatives", PACK_TYPE_EDGE),
            Map.entry("art/arcane/iris/generation/block/BlockDataMergeSupport", BUKKIT_BLOCK_EDGE),
            Map.entry("art/arcane/iris/generation/block/IrisCustomData", BUKKIT_BLOCK_EDGE),
            Map.entry("art/arcane/iris/generation/block/LegacyTileData", PACK_TYPE_EDGE),
            Map.entry("art/arcane/iris/generation/block/TileData", PACK_TYPE_EDGE),
            Map.entry("art/arcane/iris/generation/chunk/ChunkDataHunkView", BUKKIT_CHUNK_BUFFER),
            Map.entry("art/arcane/iris/generation/chunk/ChunkDataOutput", BUKKIT_CHUNK_BUFFER),
            Map.entry("art/arcane/iris/generation/chunk/LinkedTerrainChunk", BUKKIT_CHUNK_BUFFER),
            Map.entry("art/arcane/iris/generation/chunk/TerrainChunk", BUKKIT_CHUNK_BUFFER),
            Map.entry("art/arcane/iris/generation/decoration/DecoratorCore", BUKKIT_BLOCK_EDGE),
            Map.entry("art/arcane/iris/generation/decoration/IrisSpeleothems", BUKKIT_BLOCK_EDGE),
            Map.entry("art/arcane/iris/generation/decoration/IrisSurface", PACK_TYPE_EDGE),
            Map.entry("art/arcane/iris/generation/decoration/tree/IrisTree", PACK_TYPE_EDGE),
            Map.entry("art/arcane/iris/generation/geometry/AxisAlignedBB", BUKKIT_BLOCK_EDGE),
            Map.entry("art/arcane/iris/generation/runtime/BukkitEngineWorldManager", BUKKIT_WORLD_SERVICE),
            Map.entry("art/arcane/iris/generation/runtime/EngineAssignedWorldManager", BUKKIT_WORLD_SERVICE),
            Map.entry("art/arcane/iris/generation/runtime/GlobalCacheSVC", BUKKIT_WORLD_SERVICE),
            Map.entry("art/arcane/iris/generation/runtime/IrisWorldManager", BUKKIT_WORLD_SERVICE),
            Map.entry("art/arcane/iris/generation/runtime/MarkerSpawnScanner", BUKKIT_WORLD_SERVICE),
            Map.entry("art/arcane/iris/generation/runtime/WorldBlockDropRouter", BUKKIT_WORLD_SERVICE),
            Map.entry("art/arcane/iris/generation/runtime/WorldChunkMaintenance", BUKKIT_WORLD_SERVICE),
            Map.entry("art/arcane/iris/generation/runtime/WorldEntitySpawner", BUKKIT_WORLD_SERVICE),
            Map.entry("art/arcane/iris/generation/runtime/WorldTeleportWarmup", BUKKIT_WORLD_SERVICE),
            Map.entry("art/arcane/iris/generation/validation/GoldenHashScanner", BUKKIT_ONLY_PENDING_MOVE),
            Map.entry("art/arcane/iris/pack/IrisPackBenchmarking", "benchmarks a pack by creating a Bukkit world"),
            Map.entry("art/arcane/iris/pack/datapack/DatapackIngestService", BUKKIT_SERVER_INSTALL),
            Map.entry("art/arcane/iris/pack/datapack/ServerConfigurator", BUKKIT_SERVER_INSTALL),
            Map.entry("art/arcane/iris/pack/validation/IrisCompat", PACK_TYPE_EDGE),
            Map.entry("art/arcane/iris/pack/validation/IrisCompatabilityBlockFilter", PACK_TYPE_EDGE),
            Map.entry("art/arcane/iris/pack/validation/IrisCompatabilityItemFilter", PACK_TYPE_EDGE),
            Map.entry("art/arcane/iris/pack/value/IrisDirection", PACK_TYPE_EDGE),
            Map.entry("art/arcane/iris/platform/bootstrap/Bindings", RELOCATED_LIBRARY_USER),
            Map.entry("art/arcane/iris/platform/bootstrap/SlimJar", "loads runtime libraries through the hosting Bukkit plugin"),
            Map.entry("art/arcane/iris/platform/reflect/KeyedType", "resolves pack keys against Bukkit Keyed registries"),
            Map.entry("art/arcane/iris/structure/BulkStructureImporter", BUKKIT_STRUCTURE_IMPORT),
            Map.entry("art/arcane/iris/structure/FeatureImporter", BUKKIT_ONLY_PENDING_MOVE),
            Map.entry("art/arcane/iris/structure/StructureCaptureImporter", BUKKIT_ONLY_PENDING_MOVE),
            Map.entry("art/arcane/iris/structure/StructureImporter", BUKKIT_STRUCTURE_IMPORT),
            Map.entry("art/arcane/iris/structure/VillageImporter", BUKKIT_STRUCTURE_IMPORT),
            Map.entry("art/arcane/iris/structure/object/IrisObject", PACK_TYPE_EDGE),
            Map.entry("art/arcane/iris/structure/object/IrisObjectPlacement", PACK_TYPE_EDGE),
            Map.entry("art/arcane/iris/structure/object/IrisObjectRotation", PACK_TYPE_EDGE),
            Map.entry("art/arcane/iris/world/safeguard/Tasks", "startup checks that inspect the running Bukkit server"));

    private static final String BUKKIT_LINKED_CONTROL = "art/arcane/iris/platform/bukkit/BukkitPlatform";
    private static final String BUKKIT_FREE_CONTROL = "art/arcane/iris/pack/loading/IrisData";
    private static final int MINIMUM_SCANNED_CLASSES = 2000;

    @Test
    public void cleanedPackagesDoNotLinkToBukkit() throws Exception {
        List<String> violations = new ArrayList<>();
        for (String type : bukkitLinkedClassesInCleanedPackages()) {
            if (!EXCEPTIONS.containsKey(type)) {
                violations.add("\n  " + type.replace('/', '.'));
            }
        }

        assertTrue("These core classes link to org.bukkit; move them to adapters/bukkit/plugin under the same package, "
                + "or reach the platform through spi and core's platform-neutral types:" + String.join("", violations),
                violations.isEmpty());
    }

    @Test
    public void everyExceptionStillLinksToBukkit() throws Exception {
        Set<String> linked = bukkitLinkedClassesInCleanedPackages();
        List<String> stale = new ArrayList<>();
        for (String type : new TreeSet<>(EXCEPTIONS.keySet())) {
            if (!linked.contains(type)) {
                stale.add("\n  " + type.replace('/', '.'));
            }
        }

        assertTrue("These exceptions no longer link to org.bukkit or left core; remove them:" + String.join("", stale),
                stale.isEmpty());
    }

    @Test
    public void theScanTellsBukkitLinkedClassesFromBukkitFreeOnes() throws Exception {
        assertTrue("BukkitPlatform implements the Bukkit platform binding; if the scan cannot see that it proves nothing",
                linksToBukkit(classesRoot().resolve(BUKKIT_LINKED_CONTROL + ".class")));
        assertTrue("IrisData loads packs on every platform and must not read as Bukkit-linked",
                !linksToBukkit(classesRoot().resolve(BUKKIT_FREE_CONTROL + ".class")));
    }

    private static Set<String> bukkitLinkedClassesInCleanedPackages() throws Exception {
        Path root = classesRoot();
        Set<String> linked = new TreeSet<>();
        int scanned = 0;
        try (Stream<Path> tree = Files.walk(root)) {
            for (Path file : tree.filter(candidate -> candidate.toString().endsWith(".class")).toList()) {
                String internalName = root.relativize(file).toString().replace('\\', '/');
                if (!isInCleanedPackage(internalName)) {
                    continue;
                }
                scanned++;
                if (linksToBukkit(file)) {
                    linked.add(outerClassOf(internalName));
                }
            }
        }
        assertTrue("the gate scanned only " + scanned + " classes in the cleaned packages, so it proves nothing",
                scanned >= MINIMUM_SCANNED_CLASSES);
        return linked;
    }

    private static boolean linksToBukkit(Path classFile) throws IOException {
        return ClassFileFacts.read(Files.readAllBytes(classFile)).linksToPackage(BUKKIT_PACKAGE);
    }

    private static boolean isInCleanedPackage(String internalName) {
        return CLEANED_PACKAGES.stream().anyMatch(internalName::startsWith);
    }

    private static String outerClassOf(String classFileName) {
        String withoutSuffix = classFileName.substring(0, classFileName.length() - ".class".length());
        int nested = withoutSuffix.indexOf('$');
        return nested < 0 ? withoutSuffix : withoutSuffix.substring(0, nested);
    }

    private static Path classesRoot() throws Exception {
        Path root = Path.of(IrisData.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        if (!Files.isDirectory(root)) {
            throw new IOException("core classes must be a directory to scan, got " + root);
        }
        return root;
    }
}
