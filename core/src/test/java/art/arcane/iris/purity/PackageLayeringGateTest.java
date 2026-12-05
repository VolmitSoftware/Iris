package art.arcane.iris.purity;

import art.arcane.iris.pack.loading.IrisData;
import org.junit.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;

import static org.junit.Assert.assertTrue;

/**
 * Keeps core's packages layered. A package may link to packages in its own layer or in a layer below it; a link to a
 * layer above is a back-edge. The back-edges that predate this gate are counted in {@link #BACK_EDGE_LEDGER}, which may
 * only shrink: a new back-edge fails, and so does a ledger number higher than what the code still has.
 * <p>
 * A package here is a top-level package under {@code art.arcane.iris} with its classes, or one level down for the
 * subpackages, so {@code pack.schema} covers everything under {@code art.arcane.iris.pack.schema}. A back-edge is counted
 * once per pair of top-level types, read from the class files: class constants, descriptors, signatures and
 * annotations all count, so a fully-qualified name links like an import does. Constants javac inlines leave no link.
 */
public class PackageLayeringGateTest {
    private static final String IRIS_PREFIX = "art/arcane/iris/";
    private static final String ROOT_PACKAGE = "(root)";
    private static final int MINIMUM_SCANNED_TYPES = 1500;
    private static final Comparator<TypeLink> LINK_ORDER = Comparator.comparing(TypeLink::from).thenComparing(TypeLink::to);

    /**
     * Bottom to top. The most specific package entry decides a package's layer.
     */
    private static final List<Layer> LAYERS = List.of(
            new Layer("foundation", ROOT_PACKAGE, "configuration", "localization", "generation.concurrent", "generation.simd",
                    "generation.cache", "platform.reflect", "platform.registry"),
            new Layer("pack model core", "pack.schema", "pack.value", "pack.loading", "pack.validation",
                    "generation.geometry"),
            new Layer("structures", "structure"),
            new Layer("generation", "generation"),
            new Layer("world", "world"),
            new Layer("pack tooling", "pack"),
            new Layer("studio", "studio"),
            new Layer("platform entry points", "platform", "integration", "diagnostics"),
            new Layer("commands", "command"));

    private static final Map<String, Integer> BACK_EDGE_LEDGER = Map.ofEntries(
            Map.entry("configuration -> world", 2),
            Map.entry("configuration -> world.pregen", 1),
            Map.entry("generation.biome -> pack.datapack", 2),
            Map.entry("generation.biome -> studio.render", 2),
            Map.entry("generation.biome -> world", 1),
            Map.entry("generation.biome -> world.entity", 2),
            Map.entry("generation.biome -> world.loot", 2),
            Map.entry("generation.block -> integration", 2),
            Map.entry("generation.block -> platform.bukkit", 3),
            Map.entry("generation.block -> world.task", 1),
            Map.entry("generation.chunk -> platform.bukkit", 4),
            Map.entry("generation.context -> world.history", 1),
            Map.entry("generation.decoration -> platform.bukkit", 1),
            Map.entry("generation.geometry -> platform.bukkit", 1),
            Map.entry("generation.hydrology -> studio.generation", 1),
            Map.entry("generation.hydrology -> world", 1),
            Map.entry("generation.locator -> studio.generation", 1),
            Map.entry("generation.locator -> world.history", 16),
            Map.entry("generation.mantle -> integration", 6),
            Map.entry("generation.mantle -> world", 8),
            Map.entry("generation.mantle -> world.history", 1),
            Map.entry("generation.mantle -> world.storage", 15),
            Map.entry("generation.mantle -> world.task", 1),
            Map.entry("generation.noise -> world.history", 1),
            Map.entry("generation.runtime -> pack", 7),
            Map.entry("generation.runtime -> platform.bukkit", 1),
            Map.entry("generation.runtime -> platform.protocol", 2),
            Map.entry("generation.runtime -> studio", 2),
            Map.entry("generation.runtime -> studio.generation", 3),
            Map.entry("generation.runtime -> studio.render", 2),
            Map.entry("generation.runtime -> studio.view", 1),
            Map.entry("generation.runtime -> world", 19),
            Map.entry("generation.runtime -> world.entity", 2),
            Map.entry("generation.runtime -> world.history", 62),
            Map.entry("generation.runtime -> world.lifecycle", 1),
            Map.entry("generation.runtime -> world.pregen", 1),
            Map.entry("generation.runtime -> world.storage", 2),
            Map.entry("generation.runtime -> world.task", 2),
            Map.entry("generation.stage -> integration", 2),
            Map.entry("generation.stage -> world", 3),
            Map.entry("generation.stage -> world.history", 9),
            Map.entry("generation.stage -> world.storage", 2),
            Map.entry("generation.terrain -> pack.datapack", 7),
            Map.entry("generation.terrain -> studio", 2),
            Map.entry("generation.terrain -> studio.generation", 1),
            Map.entry("generation.terrain -> studio.render", 1),
            Map.entry("generation.terrain -> world", 3),
            Map.entry("generation.terrain -> world.entity", 5),
            Map.entry("generation.terrain -> world.history", 2),
            Map.entry("generation.terrain -> world.loot", 4),
            Map.entry("pack -> platform.bootstrap", 1),
            Map.entry("pack.datapack -> platform.bootstrap", 1),
            Map.entry("pack.datapack -> platform.bukkit", 9),
            Map.entry("pack.datapack -> studio.workspace", 2),
            Map.entry("pack.ingest -> studio.workspace", 1),
            Map.entry("pack.loading -> generation.biome", 4),
            Map.entry("pack.loading -> generation.block", 3),
            Map.entry("pack.loading -> generation.context", 1),
            Map.entry("pack.loading -> generation.decoration", 1),
            Map.entry("pack.loading -> generation.image", 4),
            Map.entry("pack.loading -> generation.noise", 2),
            Map.entry("pack.loading -> generation.runtime", 11),
            Map.entry("pack.loading -> generation.terrain", 4),
            Map.entry("pack.loading -> pack", 2),
            Map.entry("pack.loading -> pack.mod", 1),
            Map.entry("pack.loading -> structure.authoring", 2),
            Map.entry("pack.loading -> structure.graph", 1),
            Map.entry("pack.loading -> structure.jigsaw", 2),
            Map.entry("pack.loading -> structure.object", 5),
            Map.entry("pack.loading -> structure.placement", 2),
            Map.entry("pack.loading -> world.entity", 3),
            Map.entry("pack.loading -> world.history", 5),
            Map.entry("pack.loading -> world.loot", 2),
            Map.entry("pack.loading -> world.task", 2),
            Map.entry("pack.schema -> generation.mantle", 3),
            Map.entry("pack.schema -> generation.runtime", 5),
            Map.entry("pack.schema -> structure", 1),
            Map.entry("pack.schema -> world.task", 1),
            Map.entry("pack.validation -> generation.biome", 1),
            Map.entry("pack.validation -> generation.block", 2),
            Map.entry("pack.validation -> generation.decoration", 1),
            Map.entry("pack.validation -> platform.bukkit", 3),
            Map.entry("pack.validation -> structure.object", 6),
            Map.entry("pack.validation -> world.entity", 1),
            Map.entry("pack.validation -> world.loot", 1),
            Map.entry("pack.validation -> world.task", 1),
            Map.entry("structure -> generation.block", 3),
            Map.entry("structure -> platform.bukkit", 4),
            Map.entry("structure.authoring -> world.storage", 1),
            Map.entry("structure.conversion -> pack", 2),
            Map.entry("structure.export -> generation.block", 1),
            Map.entry("structure.export -> pack.datapack", 10),
            Map.entry("structure.graph -> generation.runtime", 1),
            Map.entry("structure.nativegen -> generation.biome", 2),
            Map.entry("structure.nativegen -> generation.block", 1),
            Map.entry("structure.nativegen -> generation.decoration", 2),
            Map.entry("structure.nativegen -> generation.mantle", 2),
            Map.entry("structure.nativegen -> generation.runtime", 24),
            Map.entry("structure.nativegen -> generation.terrain", 6),
            Map.entry("structure.nativegen -> world.history", 6),
            Map.entry("structure.object -> generation.block", 40),
            Map.entry("structure.object -> generation.cave", 11),
            Map.entry("structure.object -> generation.decoration", 22),
            Map.entry("structure.object -> generation.hydrology", 2),
            Map.entry("structure.object -> generation.mantle", 3),
            Map.entry("structure.object -> generation.noise", 12),
            Map.entry("structure.object -> generation.runtime", 32),
            Map.entry("structure.object -> generation.stream", 2),
            Map.entry("structure.object -> generation.terrain", 12),
            Map.entry("structure.object -> integration", 3),
            Map.entry("structure.object -> platform.bukkit", 3),
            Map.entry("structure.object -> world.entity", 2),
            Map.entry("structure.object -> world.history", 2),
            Map.entry("structure.object -> world.loot", 3),
            Map.entry("structure.object -> world.storage", 4),
            Map.entry("structure.object -> world.task", 1),
            Map.entry("structure.placement -> generation.biome", 6),
            Map.entry("structure.placement -> generation.block", 3),
            Map.entry("structure.placement -> generation.decoration", 3),
            Map.entry("structure.placement -> generation.hydrology", 3),
            Map.entry("structure.placement -> generation.image", 1),
            Map.entry("structure.placement -> generation.mantle", 1),
            Map.entry("structure.placement -> generation.runtime", 24),
            Map.entry("structure.placement -> generation.stage", 1),
            Map.entry("structure.placement -> generation.stream", 4),
            Map.entry("structure.placement -> generation.terrain", 11),
            Map.entry("structure.placement -> world", 1),
            Map.entry("structure.placement -> world.loot", 4),
            Map.entry("studio.generation -> platform.bukkit", 2),
            Map.entry("studio.object -> platform.bukkit", 2),
            Map.entry("studio.view -> platform.protocol", 1),
            Map.entry("studio.workspace -> platform.bukkit", 1),
            Map.entry("studio.workspace -> platform.generation", 1),
            Map.entry("world -> pack", 2),
            Map.entry("world -> platform.bootstrap", 1),
            Map.entry("world.entity -> command", 2),
            Map.entry("world.entity -> integration", 2),
            Map.entry("world.entity -> platform.bukkit", 5),
            Map.entry("world.history -> pack", 5),
            Map.entry("world.history -> pack.datapack", 7),
            Map.entry("world.history -> studio", 1),
            Map.entry("world.lifecycle -> pack", 1),
            Map.entry("world.loot -> integration", 2),
            Map.entry("world.loot -> platform.bukkit", 2),
            Map.entry("world.pregen -> platform.generation", 1),
            Map.entry("world.pregen -> platform.protocol", 1),
            Map.entry("world.pregen -> studio.view", 1),
            Map.entry("world.runtime -> platform.agent", 1),
            Map.entry("world.runtime -> platform.bukkit", 2),
            Map.entry("world.runtime -> platform.generation", 1),
            Map.entry("world.safeguard -> diagnostics.splash", 2),
            Map.entry("world.storage -> integration", 2),
            Map.entry("world.storage -> platform.bukkit", 3),
            Map.entry("world.task -> platform.bukkit", 1));

    record Layer(String name, List<String> packages) {
        Layer(String name, String... packages) {
            this(name, List.of(packages));
        }
    }

    record TypeLink(String from, String to) {
    }

    @Test
    public void noPackageGainsALinkToALayerAboveIt() throws Exception {
        Map<String, Set<TypeLink>> backEdges = backEdgesByPackagePair();
        List<String> grown = new ArrayList<>();
        backEdges.forEach((pair, links) -> {
            int allowed = BACK_EDGE_LEDGER.getOrDefault(pair, 0);
            if (links.size() > allowed) {
                grown.add("\n  " + pair + ": " + links.size() + " (ledger " + allowed + ")" + describe(links));
            }
        });

        assertTrue("These packages link to a layer above their own; move the type to the layer it belongs to or "
                + "invert the dependency with an interface the lower layer owns:" + String.join("", grown), grown.isEmpty());
    }

    @Test
    public void theLedgerShrinksWithTheCode() throws Exception {
        Map<String, Set<TypeLink>> backEdges = backEdgesByPackagePair();
        List<String> stale = new ArrayList<>();
        BACK_EDGE_LEDGER.forEach((pair, allowed) -> {
            int actual = backEdges.getOrDefault(pair, Set.of()).size();
            if (actual < allowed) {
                stale.add("\n  " + ledgerEntry(pair, actual));
            }
        });

        assertTrue("These back-edges shrank; lower their ledger entries to:" + String.join("", stale), stale.isEmpty());
    }

    @Test
    public void everyPackageHasALayer() throws Exception {
        Set<String> unplaced = new TreeSet<>();
        for (String packageName : packagesByType().values()) {
            if (layerOf(packageName) < 0) {
                unplaced.add(packageName);
            }
        }

        assertTrue("These packages have no layer; add them to LAYERS: " + unplaced, unplaced.isEmpty());
    }

    private static Map<String, Set<TypeLink>> backEdgesByPackagePair() throws Exception {
        Path root = classesRoot();
        Map<String, String> packagesByType = packagesByType();
        assertTrue("the gate saw only " + packagesByType.size() + " types, so it proves nothing",
                packagesByType.size() >= MINIMUM_SCANNED_TYPES);
        Map<String, Set<TypeLink>> backEdges = new TreeMap<>();
        for (Path classFile : classFiles(root)) {
            String from = topLevelType(root.relativize(classFile));
            String fromPackage = packagesByType.get(from);
            ClassFileFacts facts = ClassFileFacts.read(Files.readAllBytes(classFile));
            for (String linked : facts.linkedNamesUnder(IRIS_PREFIX)) {
                String to = topLevelType(linked);
                String toPackage = packagesByType.get(to);
                if (toPackage == null || layerOf(fromPackage) >= layerOf(toPackage)) {
                    continue;
                }
                backEdges.computeIfAbsent(fromPackage + " -> " + toPackage, ignored -> new TreeSet<>(LINK_ORDER))
                        .add(new TypeLink(from, to));
            }
        }
        return backEdges;
    }

    private static Map<String, String> packagesByType() throws Exception {
        Path root = classesRoot();
        Map<String, String> packages = new HashMap<>();
        for (Path classFile : classFiles(root)) {
            String type = topLevelType(root.relativize(classFile));
            packages.put(type, packageOf(type));
        }
        return packages;
    }

    private static List<Path> classFiles(Path root) throws IOException {
        try (Stream<Path> tree = Files.walk(root.resolve(IRIS_PREFIX))) {
            return tree.filter(candidate -> candidate.toString().endsWith(".class")).toList();
        }
    }

    private static String topLevelType(Path classFile) {
        String internalName = classFile.toString().replace('\\', '/');
        return topLevelType(internalName.substring(0, internalName.length() - ".class".length()));
    }

    private static String topLevelType(String internalName) {
        int nested = internalName.indexOf('$');
        return nested < 0 ? internalName : internalName.substring(0, nested);
    }

    /**
     * The top-level package, or its first subpackage for a type that lives deeper.
     */
    private static String packageOf(String topLevelType) {
        String[] segments = topLevelType.substring(IRIS_PREFIX.length()).split("/");
        return switch (segments.length) {
            case 1 -> ROOT_PACKAGE;
            case 2 -> segments[0];
            default -> segments[0] + "." + segments[1];
        };
    }

    private static int layerOf(String packageName) {
        int layer = -1;
        int matchedLength = -1;
        for (int index = 0; index < LAYERS.size(); index++) {
            for (String entry : LAYERS.get(index).packages()) {
                boolean covers = packageName.equals(entry) || packageName.startsWith(entry + ".");
                if (covers && entry.length() > matchedLength) {
                    layer = index;
                    matchedLength = entry.length();
                }
            }
        }
        return layer;
    }

    private static String describe(Set<TypeLink> links) {
        StringBuilder description = new StringBuilder();
        for (TypeLink link : links) {
            description.append("\n      ").append(dotted(link.from())).append(" -> ").append(dotted(link.to()));
        }
        return description.toString();
    }

    private static String ledgerEntry(String pair, int count) {
        return "Map.entry(\"" + pair + "\", " + count + "),";
    }

    private static String dotted(String internalName) {
        return internalName.substring(IRIS_PREFIX.length()).replace('/', '.');
    }

    private static Path classesRoot() throws Exception {
        Path root = Path.of(IrisData.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        if (!Files.isDirectory(root)) {
            throw new IOException("core classes must be a directory to scan, got " + root);
        }
        return root;
    }
}
