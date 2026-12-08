package art.arcane.iris.purity;

import art.arcane.iris.pack.loading.IrisData;
import art.arcane.volmlib.util.matter.MatterSlice;
import org.junit.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.Assert.assertTrue;

/**
 * Keeps Bukkit out of core.
 * <p>
 * No core class may link to an {@code org.bukkit} type: no class constant, member descriptor or generic signature may
 * name one. Bukkit-only code belongs in {@code adapters/bukkit/plugin}, under the same package name so the shipped jar
 * and its name-based lookups stay as they are. Core still compiles against paper-api because VolmLib types it builds
 * on name Bukkit types in their signatures, so this scan, not the compiler, is what holds the line.
 */
public class BukkitFreePackageGateTest {
    private static final String BUKKIT_PACKAGE = "org/bukkit/";
    private static final String CORE_PACKAGE = "art/arcane/iris/";
    private static final Class<?> BUKKIT_LINKED_CONTROL = MatterSlice.class;
    private static final Class<?> BUKKIT_FREE_CONTROL = IrisData.class;
    private static final int MINIMUM_SCANNED_CLASSES = 2000;

    @Test
    public void coreClassesDoNotLinkToBukkit() throws Exception {
        List<String> violations = new ArrayList<>();
        for (String type : bukkitLinkedCoreClasses()) {
            violations.add("\n  " + type.replace('/', '.'));
        }

        assertTrue("These core classes link to org.bukkit; move them to adapters/bukkit/plugin under the same package, "
                + "or reach the platform through spi and core's platform-neutral types:" + String.join("", violations),
                violations.isEmpty());
    }

    @Test
    public void theScanTellsBukkitLinkedClassesFromBukkitFreeOnes() throws Exception {
        assertTrue("MatterSlice writes into Bukkit locations; if the scan cannot see that it proves nothing",
                linksToBukkit(BUKKIT_LINKED_CONTROL));
        assertTrue("IrisData loads packs on every platform and must not read as Bukkit-linked",
                !linksToBukkit(BUKKIT_FREE_CONTROL));
    }

    private static List<String> bukkitLinkedCoreClasses() throws Exception {
        Path root = classesRoot();
        List<String> linked = new ArrayList<>();
        int scanned = 0;
        try (Stream<Path> tree = Files.walk(root)) {
            for (Path file : tree.filter(candidate -> candidate.toString().endsWith(".class")).sorted().toList()) {
                String internalName = root.relativize(file).toString().replace('\\', '/');
                if (!internalName.startsWith(CORE_PACKAGE)) {
                    continue;
                }
                scanned++;
                if (linksToBukkit(Files.readAllBytes(file))) {
                    linked.add(outerClassOf(internalName));
                }
            }
        }
        assertTrue("the gate scanned only " + scanned + " core classes, so it proves nothing",
                scanned >= MINIMUM_SCANNED_CLASSES);
        return linked.stream().distinct().toList();
    }

    private static boolean linksToBukkit(Class<?> type) throws IOException {
        try (InputStream classFile = type.getResourceAsStream(type.getSimpleName() + ".class")) {
            if (classFile == null) {
                throw new IOException("cannot read the class file of " + type.getName());
            }
            return linksToBukkit(classFile.readAllBytes());
        }
    }

    private static boolean linksToBukkit(byte[] classFile) throws IOException {
        return ClassFileFacts.read(classFile).linksToPackage(BUKKIT_PACKAGE);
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
