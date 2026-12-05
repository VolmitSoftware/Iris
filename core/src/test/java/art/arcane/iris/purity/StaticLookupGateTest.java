package art.arcane.iris.purity;

import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.platform.LiveEngineEnvironment;
import org.junit.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Keeps the process-wide lookups out of the packages whose classes receive their settings, platform and services
 * from whoever builds them.
 * <p>
 * A class in a cleaned package may not link to {@code IrisSettings.get()}, {@code IrisPlatforms}, {@code IrisServices},
 * {@code IrisToolbelt} or {@code Bukkit}'s static entry points. Method references count: {@code IrisSettings::get}
 * links to the same member a direct call does. To clean another package, add it to {@link #CLEANED_PACKAGES}; a class
 * that keeps a lookup for a reason the code cannot avoid goes into {@link #EXCEPTIONS} with that reason.
 */
public class StaticLookupGateTest {
    private static final List<String> CLEANED_PACKAGES = List.of(
            "art/arcane/iris/diagnostics/splash/",
            "art/arcane/iris/generation/",
            "art/arcane/iris/integration/data/",
            "art/arcane/iris/pack/datapack/export/compile/biome/",
            "art/arcane/iris/pack/datapack/export/compile/cave/",
            "art/arcane/iris/pack/datapack/export/compile/decoration/",
            "art/arcane/iris/pack/datapack/export/compile/noise/",
            "art/arcane/iris/pack/datapack/export/compile/structure/",
            "art/arcane/iris/pack/datapack/export/compile/subterrain/",
            "art/arcane/iris/pack/datapack/export/compile/surface/",
            "art/arcane/iris/pack/datapack/export/compile/terrain/",
            "art/arcane/iris/pack/datapack/export/emit/",
            "art/arcane/iris/pack/datapack/export/ir/",
            "art/arcane/iris/pack/datapack/export/lower/",
            "art/arcane/iris/pack/datapack/v1192/",
            "art/arcane/iris/pack/datapack/v1206/",
            "art/arcane/iris/pack/datapack/v1213/",
            "art/arcane/iris/pack/datapack/v1217/",
            "art/arcane/iris/pack/datapack/v263/",
            "art/arcane/iris/pack/ingest/",
            "art/arcane/iris/pack/loading/",
            "art/arcane/iris/pack/mod/",
            "art/arcane/iris/pack/schema/",
            "art/arcane/iris/pack/validation/",
            "art/arcane/iris/pack/value/",
            "art/arcane/iris/platform/biome/",
            "art/arcane/iris/platform/bukkit/nms/v1X/",
            "art/arcane/iris/platform/protocol/",
            "art/arcane/iris/platform/reflect/",
            "art/arcane/iris/structure/authoring/",
            "art/arcane/iris/structure/conversion/",
            "art/arcane/iris/structure/export/",
            "art/arcane/iris/structure/graph/",
            "art/arcane/iris/structure/jigsaw/",
            "art/arcane/iris/structure/nativegen/",
            "art/arcane/iris/structure/object/matter/",
            "art/arcane/iris/structure/placement/",
            "art/arcane/iris/studio/generation/",
            "art/arcane/iris/studio/jigsaw/",
            "art/arcane/iris/studio/map/components/",
            "art/arcane/iris/studio/render/",
            "art/arcane/iris/studio/tree/",
            "art/arcane/iris/world/task/jobs/",
            "art/arcane/iris/world/tree/");

    private static final Map<String, Set<Lookup>> EXCEPTIONS = Map.ofEntries(
            // The shared worker pools are created when the class loads, before any engine exists, and size
            // themselves from the live settings for the life of the process.
            Map.entry("art/arcane/iris/generation/concurrent/MultiBurst", EnumSet.of(Lookup.SETTINGS)),
            // The kernel set is chosen once per process, when the class loads.
            Map.entry("art/arcane/iris/generation/simd/SimdSupport", EnumSet.of(Lookup.SETTINGS)),
            // Static block-state facades used from pack types; they cache per bound platform and follow rebinds.
            Map.entry("art/arcane/iris/generation/block/BlockStates", EnumSet.of(Lookup.PLATFORM)),
            Map.entry("art/arcane/iris/generation/block/BoundBlockState", EnumSet.of(Lookup.PLATFORM)),
            // Bukkit-only edges: loot tables, block tags and chunk data exist only through the server.
            Map.entry("art/arcane/iris/generation/block/LegacyTileData", EnumSet.of(Lookup.BUKKIT)),
            Map.entry("art/arcane/iris/generation/chunk/LinkedTerrainChunk", EnumSet.of(Lookup.BUKKIT)),
            // The one bridge from pack loading to the running process; every pack reads through it on use.
            Map.entry("art/arcane/iris/pack/loading/PackEnvironment", EnumSet.of(Lookup.SETTINGS, Lookup.PLATFORM, Lookup.SERVICES)),
            // loadAny searches every installed pack when the caller has no pack of its own to start from.
            Map.entry("art/arcane/iris/pack/loading/IrisData", EnumSet.of(Lookup.PLATFORM)),
            // One report for the whole process that holds its lines until a platform is bound to show them.
            Map.entry("art/arcane/iris/pack/loading/UnknownFieldReport", EnumSet.of(Lookup.PLATFORM)),
            // A gate asked for without a pack, as IrisBiomeCustom.generateJson does when its caller has no gate,
            // reads the registries of the platform bound to the process.
            Map.entry("art/arcane/iris/pack/validation/ContentGate", EnumSet.of(Lookup.PLATFORM)));

    private static final int MINIMUM_SCANNED_CLASSES = 500;

    enum Lookup {
        SETTINGS("art/arcane/iris/configuration/IrisSettings", Set.of("get", "settings")),
        PLATFORM("art/arcane/iris/spi/IrisPlatforms", Set.of()),
        SERVICES("art/arcane/iris/spi/IrisServices", Set.of()),
        TOOLBELT("art/arcane/iris/world/IrisToolbelt", Set.of()),
        BUKKIT("org/bukkit/Bukkit", Set.of());

        private final String owner;
        private final Set<String> members;

        Lookup(String owner, Set<String> members) {
            this.owner = owner;
            this.members = members;
        }

        boolean matches(ClassFileFacts.MemberReference reference) {
            return owner.equals(reference.owner()) && (members.isEmpty() || members.contains(reference.name()));
        }
    }

    @Test
    public void cleanedPackagesReceiveTheirDependenciesInsteadOfLookingThemUp() throws Exception {
        Map<String, Set<Lookup>> found = lookupsInCleanedPackages();
        List<String> violations = new ArrayList<>();
        found.forEach((type, lookups) -> {
            Set<Lookup> unexpected = EnumSet.copyOf(lookups);
            unexpected.removeAll(EXCEPTIONS.getOrDefault(type, Set.of()));
            if (!unexpected.isEmpty()) {
                violations.add("\n  " + type.replace('/', '.') + " " + unexpected);
            }
        });

        assertTrue("These classes look up process-wide state again; take it from the engine or the constructor:"
                + String.join("", violations), violations.isEmpty());
    }

    @Test
    public void everyExceptionIsStillNeeded() throws Exception {
        Map<String, Set<Lookup>> found = lookupsInCleanedPackages();
        List<String> stale = new ArrayList<>();
        EXCEPTIONS.forEach((type, allowed) -> {
            Set<Lookup> unused = EnumSet.copyOf(allowed);
            unused.removeAll(found.getOrDefault(type, Set.of()));
            if (!unused.isEmpty()) {
                stale.add("\n  " + type.replace('/', '.') + " " + unused);
            }
        });

        assertTrue("These exceptions no longer match a lookup; remove them:" + String.join("", stale), stale.isEmpty());
    }

    @Test
    public void theScanSeesTheLookupsOfTheLiveEnvironment() throws Exception {
        Path classFile = classesRoot().resolve(LiveEngineEnvironment.class.getName().replace('.', '/') + ".class");
        Set<Lookup> lookups = lookupsIn(ClassFileFacts.read(Files.readAllBytes(classFile)));

        assertEquals("the composition-root helper reads settings through IrisSettings::get and the binding through "
                + "IrisPlatforms; if the scan cannot see those it proves nothing",
                EnumSet.of(Lookup.SETTINGS, Lookup.PLATFORM), lookups);
    }

    private static Map<String, Set<Lookup>> lookupsInCleanedPackages() throws Exception {
        Path root = classesRoot();
        Map<String, Set<Lookup>> found = new TreeMap<>();
        int scanned = 0;
        try (Stream<Path> tree = Files.walk(root)) {
            for (Path file : tree.filter(candidate -> candidate.toString().endsWith(".class")).toList()) {
                String internalName = root.relativize(file).toString().replace('\\', '/');
                if (!isInCleanedPackage(internalName)) {
                    continue;
                }
                scanned++;
                Set<Lookup> lookups = lookupsIn(ClassFileFacts.read(Files.readAllBytes(file)));
                if (!lookups.isEmpty()) {
                    found.computeIfAbsent(outerClassOf(internalName), ignored -> EnumSet.noneOf(Lookup.class))
                            .addAll(lookups);
                }
            }
        }
        assertTrue("the gate scanned only " + scanned + " classes in the cleaned packages, so it proves nothing",
                scanned >= MINIMUM_SCANNED_CLASSES);
        return found;
    }

    private static Set<Lookup> lookupsIn(ClassFileFacts facts) {
        Set<Lookup> lookups = EnumSet.noneOf(Lookup.class);
        for (ClassFileFacts.MemberReference reference : facts.memberReferences()) {
            for (Lookup lookup : Lookup.values()) {
                if (lookup.matches(reference)) {
                    lookups.add(lookup);
                }
            }
        }
        return lookups;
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
